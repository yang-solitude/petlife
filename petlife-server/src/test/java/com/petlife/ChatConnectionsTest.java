package com.petlife;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petlife.chat.ChatConnections;
import com.petlife.entity.Account;
import com.petlife.identity.Actor;
import com.petlife.mapper.AccountMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.springframework.web.socket.*;

class ChatConnectionsTest {
  private final AccountMapper accounts = mock(AccountMapper.class);
  private final ChatConnections connections = new ChatConnections(new ObjectMapper(), accounts);
  private final Actor actor = new Actor(1, "USER", 0);

  @AfterEach
  void shutdown() { connections.shutdown(); }

  private Account account(boolean enabled, int version) {
    var account = new Account();
    account.setEnabled(enabled);
    account.setRole("USER");
    account.setTokenVersion(version);
    return account;
  }

  private WebSocketSession session(String id, Actor identity, Instant expiry) {
    var session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn(id);
    when(session.isOpen()).thenReturn(true);
    connections.add(identity, expiry, session);
    return session;
  }

  @Test
  void fiveConnectionsShareOneQueryButNextEventRechecksRevocation() throws Exception {
    var sent = new CountDownLatch(5);
    var closed = new CountDownLatch(5);
    var sessions = new java.util.ArrayList<WebSocketSession>();
    for (int i = 0; i < 5; i++) {
      var session = session("s" + i, actor, Instant.now().plusSeconds(60));
      doAnswer(call -> { sent.countDown(); return null; }).when(session).sendMessage(any());
      doAnswer(call -> { closed.countDown(); return null; }).when(session).close(any());
      sessions.add(session);
    }
    when(accounts.selectById(1L)).thenReturn(account(true, 0), account(false, 0));
    connections.deliver(1, Map.of("type", "message"));
    Assertions.assertTrue(sent.await(5, TimeUnit.SECONDS));
    verify(accounts, times(1)).selectById(1L);
    connections.deliver(1, Map.of("type", "message"));
    Assertions.assertTrue(closed.await(5, TimeUnit.SECONDS));
    verify(accounts, times(2)).selectById(1L);
    for (var session : sessions) verify(session, times(1)).sendMessage(any());
  }

  @Test
  void eachConnectionStillChecksExpiryRoleAndVersion() throws Exception {
    when(accounts.selectById(1L)).thenReturn(account(true, 1));
    var expired = session("expired", new Actor(1, "USER", 1), Instant.now().minusSeconds(1));
    var revoked = session("revoked", actor, Instant.now().plusSeconds(60));
    var wrongRole = session("role", new Actor(1, "MERCHANT", 1), Instant.now().plusSeconds(60));
    var valid = session("valid", new Actor(1, "USER", 1), Instant.now().plusSeconds(60));
    connections.deliver(1, Map.of("type", "message"));
    verify(valid, timeout(5000)).sendMessage(any());
    for (var session : List.of(expired, revoked, wrongRole)) {
      verify(session, timeout(5000)).close(any());
      verify(session, never()).sendMessage(any());
    }
    verify(accounts, times(1)).selectById(1L);
  }

  @Test
  void databaseFailureClosesConnectionsWithoutPushing() throws Exception {
    when(accounts.selectById(1L)).thenThrow(new IllegalStateException("unavailable"));
    var session = session("s", actor, Instant.now().plusSeconds(60));
    connections.deliver(1, Map.of("type", "message"));
    verify(session, timeout(5000)).close(any());
    verify(session, never()).sendMessage(any());
  }

  @Test
  void oneBrokenConnectionDoesNotPreventOtherDelivery() throws Exception {
    when(accounts.selectById(1L)).thenReturn(account(true, 0));
    var broken = session("broken", actor, Instant.now().plusSeconds(60));
    doThrow(new java.io.IOException("closed")).when(broken).sendMessage(any());
    var good = session("good", actor, Instant.now().plusSeconds(60));
    connections.deliver(1, Map.of("type", "message"));
    verify(good, timeout(5000)).sendMessage(any());
    verify(broken, timeout(5000)).close(any());
  }

  @Test
  void replyOnlyTargetsSelectedConnectionAndMissingAccountFailsClosed() throws Exception {
    when(accounts.selectById(1L)).thenReturn(account(true, 0), (Account) null);
    var first = session("first", actor, Instant.now().plusSeconds(60));
    var second = session("second", actor, Instant.now().plusSeconds(60));
    connections.reply(actor, "first", Map.of("type", "ack"));
    verify(first, timeout(5000)).sendMessage(any());
    verify(second, never()).sendMessage(any());
    connections.reply(actor, "second", Map.of("type", "ack"));
    verify(second, timeout(5000)).close(any());
    verify(second, never()).sendMessage(any());
  }
}
