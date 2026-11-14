package com.petlife.chat;

import com.petlife.common.BusinessException;
import com.petlife.identity.Actor;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class ChatTickets {
  public record Grant(Actor actor, Instant expiresAt, Instant loginExpiresAt) {}

  private final ConcurrentHashMap<String, Grant> tickets = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();

  public synchronized String issue(Actor actor, Instant loginExpiresAt) {
    var now = Instant.now();
    tickets.entrySet().removeIf(e -> !e.getValue().expiresAt().isAfter(now));
    if (tickets.size() >= 10000) throw new BusinessException(429, "CHAT_BUSY", "连接繁忙，请稍后再试");
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    if (loginExpiresAt == null || !loginExpiresAt.isAfter(now))
      throw new BusinessException(401, "TOKEN_EXPIRED", "请重新登录");
    tickets.put(ticket, new Grant(actor, now.plusSeconds(30), loginExpiresAt));
    return ticket;
  }

  public Grant consume(String ticket) {
    var grant = ticket == null ? null : tickets.remove(ticket);
    if (grant == null
        || !grant.expiresAt().isAfter(Instant.now())
        || !grant.loginExpiresAt().isAfter(Instant.now()))
      throw new BusinessException(401, "INVALID_CHAT_TICKET", "连接凭据已失效");
    return grant;
  }
}
