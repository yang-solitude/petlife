package com.petlife.chat;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import java.util.Map;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {
  public record SendRequest(String clientMessageId, String content) {}

  public record ReadRequest(long seq) {}

  private final ChatService service;
  private final Access access;
  private final ChatTickets tickets;

  public ChatController(ChatService service, Access access, ChatTickets tickets) {
    this.service = service;
    this.access = access;
    this.tickets = tickets;
  }

  @PostMapping("/ticket")
  public ApiResponse<?> ticket(JwtAuthenticationToken auth) {
    var actor = access.current();
    service.validate(actor);
    // Carry JWT expiry with the ticket; an established socket must not outlive its login.
    String ticket = tickets.issue(actor, auth.getToken().getExpiresAt());
    return ApiResponse.ok(Map.of("ticket", ticket, "expiresAt", auth.getToken().getExpiresAt()));
  }

  @PostMapping("/conversations")
  public ApiResponse<?> open() {
    return ApiResponse.ok(service.open(access.current()));
  }

  @GetMapping("/conversations")
  public ApiResponse<?> list(@RequestParam(defaultValue = "0") long before) {
    return ApiResponse.ok(service.conversations(access.current(), before));
  }

  @GetMapping("/conversations/{id}/messages")
  public ApiResponse<?> history(
      @PathVariable long id,
      @RequestParam(defaultValue = "-1") long after,
      @RequestParam(defaultValue = "0") long before) {
    return ApiResponse.ok(service.history(access.current(), id, after, before));
  }

  @PostMapping("/conversations/{id}/messages")
  public ApiResponse<?> send(@PathVariable long id, @RequestBody SendRequest p) {
    return ApiResponse.ok(service.send(access.current(), id, p.clientMessageId(), p.content()));
  }

  @PutMapping("/conversations/{id}/read")
  public ApiResponse<?> read(@PathVariable long id, @RequestBody ReadRequest p) {
    return ApiResponse.ok(service.read(access.current(), id, p.seq()));
  }
}
