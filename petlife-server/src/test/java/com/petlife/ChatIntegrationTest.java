package com.petlife;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import com.petlife.chat.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.mapper.AccountMapper;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.*;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "petlife.initialize=true",
      "petlife.demo=true",
      "petlife.owner-password=IntegrationOwner123!",
      "petlife.demo-user-password=IntegrationUser123!",
      "petlife.jwt-secret=integration-only-random-secret-32-bytes-long",
      "petlife.verification-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "petlife.jobs-enabled=false",
      "petlife.cache-enabled=false"
    })
@ActiveProfiles("test")
@ContextConfiguration(initializers = IsolatedTestDatabase.class)
@EnabledIfEnvironmentVariable(named = "PETLIFE_INTEGRATION", matches = "true")
class ChatIntegrationTest {
  @Autowired ChatService chat;
  @Autowired ChatTickets tickets;
  @Autowired AccountMapper accounts;
  @Autowired ObjectMapper json;
  @Autowired IdentityService identity;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
  @LocalServerPort int port;
  Actor user, other, owner;
  long conversation;

  @BeforeEach
  void setup() {
    jdbc.update("DELETE FROM chat_read_cursor");
    jdbc.update("DELETE FROM chat_message");
    jdbc.update("DELETE FROM chat_conversation");
    user = actor("user_a");
    other = actor("user_b");
    owner = actor("owner");
    conversation = ((Number) chat.open(user).get("id")).longValue();
  }

  Actor actor(String username) {
    var a = accounts.findByUsername(username);
    return new Actor(a.getId(), a.getRole(), a.getTokenVersion());
  }

  @Test
  void ownershipIdempotencyAndReadCursor() {
    String key = UUID.randomUUID().toString();
    var m = chat.send(user, conversation, key, "预约前想咨询护理需求");
    assertThat(chat.send(user, conversation, key, "预约前想咨询护理需求").get("id")).isEqualTo(m.get("id"));
    assertThatThrownBy(() -> chat.send(user, conversation, key, "不同内容"))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> chat.history(other, conversation, 0, 0))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> chat.send(other, conversation, UUID.randomUUID().toString(), "越权"))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> chat.read(other, conversation, 0))
        .isInstanceOf(BusinessException.class);
    long seq = ((Number) m.get("seq")).longValue();
    chat.read(owner, conversation, seq);
    chat.read(owner, conversation, 0);
    assertThat(
            ((Number) chat.history(user, conversation, seq - 1, 0).get("peerReadSeq")).longValue())
        .isGreaterThanOrEqualTo(seq);
    assertThatThrownBy(() -> chat.read(user, conversation, Long.MAX_VALUE))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> chat.send(user, conversation, UUID.randomUUID().toString(), " "))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () -> chat.send(user, conversation, UUID.randomUUID().toString(), "x".repeat(2001)))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () ->
                chat.history(
                    new Actor(user.id(), "USER", user.tokenVersion() + 1), conversation, 0, 0))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void concurrentRetryAndSequenceAllocation() throws Exception {
    var pool = Executors.newFixedThreadPool(6);
    String key = UUID.randomUUID().toString();
    try {
      var futures = new ArrayList<Future<Map<String, Object>>>();
      for (int i = 0; i < 8; i++)
        futures.add(pool.submit(() -> chat.send(user, conversation, key, "并发重试")));
      var ids = new HashSet<Object>();
      for (var f : futures) ids.add(f.get(20, TimeUnit.SECONDS).get("id"));
      assertThat(ids).hasSize(1);
      futures.clear();
      for (int i = 0; i < 8; i++)
        futures.add(
            pool.submit(() -> chat.send(user, conversation, UUID.randomUUID().toString(), "并发消息")));
      var seqs = new TreeSet<Long>();
      for (var f : futures) seqs.add(((Number) f.get(20, TimeUnit.SECONDS).get("seq")).longValue());
      assertThat(seqs).hasSize(8);
      assertThat(seqs.last() - seqs.first()).isEqualTo(7);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void cursorPaginationUnreadCountsAndRateLimit() {
    for (int i = 0; i < 60; i++)
      chat.send(user, conversation, UUID.randomUUID().toString(), "分页消息" + i);
    assertThatThrownBy(() -> chat.send(user, conversation, UUID.randomUUID().toString(), "超过限额"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.status()).isEqualTo(429));
    var latest = chat.history(owner, conversation, -1, 0);
    @SuppressWarnings("unchecked")
    var latestItems = (List<Map<String, Object>>) latest.get("items");
    assertThat(latestItems).hasSize(50);
    assertThat(((Number) latestItems.get(0).get("seq")).longValue()).isEqualTo(11);
    @SuppressWarnings("unchecked")
    var older = (List<Map<String, Object>>) chat.history(owner, conversation, -1, 11).get("items");
    assertThat(older).hasSize(10);
    assertThat(((Number) chat.conversations(owner, 0).get(0).get("unreadCount")).longValue())
        .isEqualTo(60);
    chat.read(owner, conversation, 60);
    assertThat(((Number) chat.conversations(owner, 0).get(0).get("unreadCount")).longValue())
        .isZero();
  }

  static class Listener implements WebSocket.Listener {
    final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
    final StringBuilder buffer = new StringBuilder();

    public void onOpen(WebSocket ws) {
      ws.request(1);
    }

    public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
      buffer.append(text);
      if (last) {
        frames.add(buffer.toString());
        buffer.setLength(0);
      }
      ws.request(1);
      return null;
    }
  }

  WebSocket connect(Actor a, Listener listener) throws Exception {
    String ticket = tickets.issue(a, Instant.now().plusSeconds(60));
    return HttpClient.newHttpClient()
        .newWebSocketBuilder()
        .header("Origin", "http://localhost:5173")
        .buildAsync(
            URI.create("ws://localhost:" + port + "/api/v1/chat/ws?ticket=" + ticket), listener)
        .get(10, TimeUnit.SECONDS);
  }

  @Test
  void realWebSocketPushAndOfflineCatchup() throws Exception {
    var customerListener = new Listener();
    var ownerListener = new Listener();
    var customerSocket = connect(user, customerListener);
    var ownerSocket = connect(owner, ownerListener);
    try {
      ownerSocket.sendText("{\"type\":\"ping\"}", true).join();
      assertThat(ownerListener.frames.poll(10, TimeUnit.SECONDS)).contains("pong");
      String key = UUID.randomUUID().toString();
      customerSocket
          .sendText(
              json.writeValueAsString(
                  Map.of(
                      "type",
                      "send",
                      "conversationId",
                      conversation,
                      "clientMessageId",
                      key,
                      "content",
                      "实时咨询")),
              true)
          .join();
      String frame = ownerListener.frames.poll(10, TimeUnit.SECONDS);
      assertThat(frame).isNotNull();
      var received = json.readTree(frame);
      assertThat(received.path("message").path("clientMessageId").asText()).isEqualTo(key);
      long cursor = received.path("message").path("seq").asLong();
      ownerSocket.sendClose(WebSocket.NORMAL_CLOSURE, "offline").join();
      var saved = chat.send(user, conversation, UUID.randomUUID().toString(), "离线消息");
      @SuppressWarnings("unchecked")
      var items =
          (List<Map<String, Object>>) chat.history(owner, conversation, cursor, 0).get("items");
      assertThat(items).extracting(m -> m.get("id")).contains(saved.get("id"));
    } finally {
      customerSocket.abort();
      ownerSocket.abort();
    }
  }

  @Test
  void httpAuthTicketAndUntrustedOrigin() throws Exception {
    var client = HttpClient.newHttpClient();
    String root = "http://localhost:" + port + "/api/v1/chat";
    assertThat(
            client
                .send(
                    HttpRequest.newBuilder(URI.create(root + "/conversations")).GET().build(),
                    HttpResponse.BodyHandlers.ofString())
                .statusCode())
        .isEqualTo(401);
    String token = identity.login("user_a", "IntegrationUser123!").accessToken();
    var response =
        client.send(
            HttpRequest.newBuilder(URI.create(root + "/ticket"))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(json.readTree(response.body()).path("data").path("ticket").asText()).isNotBlank();
    String ticket = tickets.issue(user, Instant.now().plusSeconds(60));
    assertThatThrownBy(
            () ->
                client
                    .newWebSocketBuilder()
                    .header("Origin", "https://untrusted.example")
                    .buildAsync(
                        URI.create("ws://localhost:" + port + "/api/v1/chat/ws?ticket=" + ticket),
                        new Listener())
                    .get(10, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class);
  }
}
