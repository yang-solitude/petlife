package com.petlife.chat;

import com.fasterxml.jackson.databind.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.Actor;
import java.time.Instant;
import java.util.Map;
import org.slf4j.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class ChatSocket extends TextWebSocketHandler {
  private final ChatService service;
  private final ChatConnections connections;
  private final ObjectMapper json;
  private static final Logger log = LoggerFactory.getLogger(ChatSocket.class);

  public ChatSocket(ChatService service, ChatConnections connections, ObjectMapper json) {
    this.service = service;
    this.connections = connections;
    this.json = json;
  }

  private Actor actor(WebSocketSession s) {
    return (Actor) s.getAttributes().get("actor");
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession s) throws Exception {
    s.setTextMessageSizeLimit(16384);
    try {
      service.validate(actor(s));
      connections.add(actor(s), (Instant) s.getAttributes().get("expiresAt"), s);
    } catch (Exception ex) {
      s.close(CloseStatus.POLICY_VIOLATION);
    }
  }

  @Override
  protected void handleTextMessage(WebSocketSession s, TextMessage frame) throws Exception {
    try {
      if (!((Instant) s.getAttributes().get("expiresAt")).isAfter(Instant.now())) {
        s.close(CloseStatus.POLICY_VIOLATION);
        return;
      }
      service.validate(actor(s));
      JsonNode p = json.readTree(frame.getPayload());
      switch (p.path("type").asText()) {
        case "ping" -> connections.reply(actor(s), s.getId(), Map.of("type", "pong"));
        case "send" -> {
          long conversation = Long.parseLong(p.path("conversationId").asText());
          var message =
              service.send(
                  actor(s),
                  conversation,
                  p.path("clientMessageId").asText(),
                  p.path("content").asText());
          connections.reply(actor(s), s.getId(), Map.of("type", "ack", "message", message));
        }
        default -> throw new BusinessException(400, "VALIDATION_ERROR", "未知消息类型");
      }
    } catch (BusinessException ex) {
      connections.reply(
          actor(s),
          s.getId(),
          Map.of("type", "error", "code", ex.code(), "message", ex.getMessage()));
      if (ex.status() == 401 || ex.status() == 403) s.close(CloseStatus.POLICY_VIOLATION);
    } catch (IllegalArgumentException | com.fasterxml.jackson.core.JsonProcessingException ex) {
      connections.reply(
          actor(s),
          s.getId(),
          Map.of("type", "error", "code", "VALIDATION_ERROR", "message", "消息格式不合法"));
    } catch (Exception ex) {
      log.warn("Chat processing failed, account={}", actor(s).id());
      connections.reply(
          actor(s),
          s.getId(),
          Map.of("type", "error", "code", "CHAT_UNAVAILABLE", "message", "发送失败，请使用原消息重试"));
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession s, CloseStatus status) {
    connections.remove(actor(s), s.getId());
  }

  @Override
  public void handleTransportError(WebSocketSession s, Throwable ex) throws Exception {
    connections.remove(actor(s), s.getId());
    s.close(CloseStatus.SERVER_ERROR);
  }
}
