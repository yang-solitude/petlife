package com.petlife.chat;

import static com.petlife.infrastructure.RowValues.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.mapper.ChatMapper;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ChatServiceImpl implements ChatService {
  private final ChatMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final ChatConnections connections;

  public ChatServiceImpl(
      ChatMapper mapper, Transactions tx, Access access, ChatConnections connections) {
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.connections = connections;
  }

  public void validate(Actor actor) {
    tx.run(
        () -> {
          access.lock(actor);
          return null;
        });
  }

  private Map<String, Object> authorize(Actor actor, long conversation, boolean lock) {
    access.lock(actor);
    var c = MapperResults.required(mapper.conversation(conversation, lock));
    if ((actor.merchant() ? id(c, "owner_id") : id(c, "customer_id")) != actor.id())
      throw BusinessException.missing();
    return c;
  }

  public Map<String, Object> open(Actor actor) {
    return tx.run(
        () -> {
          access.user(actor);
          mapper.ensureConversation(actor.id());
          return mapper.findCustomerConversation(actor.id());
        });
  }

  public List<Map<String, Object>> conversations(Actor actor, long before) {
    if (before < 0) throw new BusinessException(400, "VALIDATION_ERROR", "分页参数错误");
    return tx.run(
        () -> {
          if (actor.merchant()) access.merchant(actor);
          else access.user(actor);
          return mapper.conversations(actor.id(), actor.merchant(), before);
        });
  }

  public Map<String, Object> history(Actor actor, long conversation, long after, long before) {
    if (after < -1 || before < 0 || (after >= 0 && before > 0))
      throw new BusinessException(400, "VALIDATION_ERROR", "分页参数错误");
    return tx.run(
        () -> {
          var c = authorize(actor, conversation, false);
          var rows = new ArrayList<>(mapper.messages(conversation, after, before));
          if (after < 0) Collections.reverse(rows);
          long peer = actor.merchant() ? id(c, "customer_id") : id(c, "owner_id");
          return args(
              "items",
              rows,
              "lastMessageSeq",
              id(c, "last_message_seq"),
              "peerReadSeq",
              mapper.readCursor(conversation, peer));
        });
  }

  public Map<String, Object> send(Actor actor, long conversation, String key, String content) {
    try {
      if (!UUID.fromString(key).toString().equals(key)) throw new IllegalArgumentException();
    } catch (Exception ex) {
      throw new BusinessException(400, "VALIDATION_ERROR", "消息编号必须是 UUID");
    }
    if (content == null || content.isBlank() || content.length() > 2000)
      throw new BusinessException(400, "VALIDATION_ERROR", "消息需为 1 至 2000 个字符");
    final String text = content.strip();
    var result =
        tx.run(
            () -> {
              MapperResults.required(mapper.lockSender(actor.id()));
              var c = authorize(actor, conversation, true);
              var existing = mapper.duplicate(conversation, actor.id(), key);
              if (existing != null) {
                BusinessException.require(
                    text.equals(str(existing, "content")), "MESSAGE_ID_REUSED", "同一消息编号不能发送不同内容");
                return args(
                    "message",
                    existing,
                    "customer",
                    id(c, "customer_id"),
                    "owner",
                    id(c, "owner_id"));
              }
              // Sender locking makes rate limiting consistent across conversations and devices.
              if (mapper.recentMessageCount(actor.id()) >= 60)
                throw new BusinessException(429, "CHAT_RATE_LIMITED", "发送过于频繁，请稍后再试");
              long seq = id(c, "last_message_seq") + 1;
              var p =
                  args(
                      "conversation",
                      conversation,
                      "seq",
                      seq,
                      "sender",
                      actor.id(),
                      "key",
                      key,
                      "content",
                      text);
              mapper.insertMessage(p);
              mapper.updateLast(conversation, seq, text);
              return args(
                  "message",
                  mapper.duplicate(conversation, actor.id(), key),
                  "customer",
                  id(c, "customer_id"),
                  "owner",
                  id(c, "owner_id"));
            });
    @SuppressWarnings("unchecked")
    var message = (Map<String, Object>) result.get("message");
    connections.deliver(id(result, "customer"), args("type", "message", "message", message));
    connections.deliver(id(result, "owner"), args("type", "message", "message", message));
    return message;
  }

  public Map<String, Object> read(Actor actor, long conversation, long seq) {
    var result =
        tx.run(
            () -> {
              var c = authorize(actor, conversation, true);
              if (seq < 0 || seq > id(c, "last_message_seq"))
                throw new BusinessException(400, "VALIDATION_ERROR", "已读位置无效");
              mapper.markRead(conversation, actor.id(), seq);
              return args(
                  "type",
                  "read",
                  "conversationId",
                  conversation,
                  "accountId",
                  actor.id(),
                  "seq",
                  mapper.readCursor(conversation, actor.id()),
                  "customer",
                  id(c, "customer_id"),
                  "owner",
                  id(c, "owner_id"));
            });
    long customer = id(result, "customer"), owner = id(result, "owner");
    result.remove("customer");
    result.remove("owner");
    connections.deliver(customer, result);
    connections.deliver(owner, result);
    return result;
  }
}
