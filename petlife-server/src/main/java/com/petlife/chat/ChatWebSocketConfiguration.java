package com.petlife.chat;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.*;
import org.springframework.http.server.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

@Configuration
@EnableWebSocket
public class ChatWebSocketConfiguration implements WebSocketConfigurer {
  private final ChatSocket socket;
  private final ChatTickets tickets;
  private final String[] origins;

  public ChatWebSocketConfiguration(
      ChatSocket socket, ChatTickets tickets, @Value("${petlife.cors-origins}") String origins) {
    this.socket = socket;
    this.tickets = tickets;
    this.origins = Arrays.stream(origins.split(",")).map(String::trim).toArray(String[]::new);
  }

  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry
        .addHandler(socket, "/api/v1/chat/ws")
        .setAllowedOrigins(origins)
        .addInterceptors(
            new HandshakeInterceptor() {
              public boolean beforeHandshake(
                  ServerHttpRequest request,
                  ServerHttpResponse response,
                  WebSocketHandler handler,
                  Map<String, Object> attributes) {
                try {
                  var grant =
                      tickets.consume(
                          UriComponentsBuilder.fromUri(request.getURI())
                              .build()
                              .getQueryParams()
                              .getFirst("ticket"));
                  attributes.put("actor", grant.actor());
                  attributes.put("expiresAt", grant.loginExpiresAt());
                  return true;
                } catch (Exception ex) {
                  response.setStatusCode(HttpStatus.UNAUTHORIZED);
                  return false;
                }
              }

              public void afterHandshake(
                  ServerHttpRequest req,
                  ServerHttpResponse res,
                  WebSocketHandler handler,
                  Exception ex) {}
            });
  }
}
