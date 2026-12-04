package com.petlife.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petlife.identity.Actor;
import com.petlife.entity.Account;
import com.petlife.mapper.AccountMapper;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

@Component
public class ChatConnections {
  record Connection(Actor actor, Instant expiresAt, WebSocketSession session) {}

  private final ConcurrentHashMap<Long, ConcurrentHashMap<String, Connection>> online =
      new ConcurrentHashMap<>();
  private final ThreadPoolExecutor executor =
      new ThreadPoolExecutor(
          2,
          4,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(256),
          new ThreadPoolExecutor.AbortPolicy());
  private final ObjectMapper json;
  private final AccountMapper accounts;

  public ChatConnections(ObjectMapper json, AccountMapper accounts) {
    this.json = json;
    this.accounts = accounts;
  }

  public void add(Actor actor, Instant expiresAt, WebSocketSession raw) {
    var connection =
        new Connection(actor, expiresAt, new ConcurrentWebSocketSessionDecorator(raw, 5000, 65536));
    online.compute(
        actor.id(),
        (id, sessions) -> {
          if (sessions == null) sessions = new ConcurrentHashMap<>();
          if (sessions.size() >= 5)
            throw new com.petlife.common.BusinessException(
                429, "CHAT_CONNECTION_LIMIT", "最多同时连接五个聊天窗口");
          sessions.put(raw.getId(), connection);
          return sessions;
        });
  }

  public void remove(Actor actor, String sessionId) {
    online.computeIfPresent(
        actor.id(),
        (id, sessions) -> {
          sessions.remove(sessionId);
          return sessions.isEmpty() ? null : sessions;
        });
  }

  private boolean valid(Connection c, Account a) {
    if (!c.expiresAt().isAfter(Instant.now())) return false;
    return a != null
        && Boolean.TRUE.equals(a.getEnabled())
        && a.getTokenVersion() == c.actor().tokenVersion()
        && a.getRole().equals(c.actor().role());
  }

  public void deliver(long account, Object event) {
    var sessions = online.get(account);
    if (sessions == null) return;
    submit(List.copyOf(sessions.values()), event);
  }

  public void reply(Actor actor, String sessionId, Object event) {
    var sessions = online.get(actor.id());
    if (sessions == null) return;
    var c = sessions.get(sessionId);
    if (c != null) submit(List.of(c), event);
  }

  private void submit(List<Connection> connections, Object event) {
    if (connections.isEmpty()) return;
    try {
      executor.execute(
          () -> {
            try {
              // 只在本次异步投递内复用账号快照，不跨事件缓存撤销状态。
              var account = accounts.selectById(connections.get(0).actor().id());
              var message = new TextMessage(json.writeValueAsString(event));
              for (var c : connections) {
                try {
                  if (!valid(c, account)) close(c);
                  else if (c.session().isOpen()) c.session().sendMessage(message);
                } catch (Exception ex) {
                  close(c);
                }
              }
            } catch (Exception ex) {
              connections.forEach(this::close);
            }
          });
    } catch (RejectedExecutionException ex) {
      connections.forEach(this::close);
    }
  }

  private void close(Connection c) {
    remove(c.actor(), c.session().getId());
    try {
      c.session().close(CloseStatus.SESSION_NOT_RELIABLE);
    } catch (Exception ignored) {
    }
  }

  @PreDestroy
  public void shutdown() {
    executor.shutdownNow();
    online.values().forEach(s -> s.values().forEach(this::close));
    online.clear();
  }
}
