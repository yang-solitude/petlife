package com.petlife.identity;

import com.petlife.common.*;
import com.petlife.identity.dto.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class IdentityController {

  private final IdentityService service;
  private final Access access;

  private record Attempts(long minute, int count) {}

  private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();

  public IdentityController(
      IdentityService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @PostMapping("/auth/register")
  public ApiResponse<?> register(@Valid @RequestBody IdentityRegistrationRequest r) {
    return ApiResponse.ok(service.register(r.username(), r.password(), r.nickname()));
  }

  @PostMapping("/auth/login")
  public ApiResponse<?> login(@Valid @RequestBody IdentityLoginRequest r, HttpServletRequest request) {
    checkLoginAttempts(request);
    return ApiResponse.ok(service.login(r.username(), r.password()));
  }

  @PostMapping("/auth/merchant/login")
  public ApiResponse<?> merchantLogin(@Valid @RequestBody IdentityLoginRequest r, HttpServletRequest request) {
    checkLoginAttempts(request);
    return ApiResponse.ok(service.merchantLogin(r.username(), r.password()));
  }

  private void checkLoginAttempts(HttpServletRequest request) {
    long minute = System.currentTimeMillis() / 60000;
    if (attempts.size() > 10000) attempts.entrySet().removeIf(e -> e.getValue().minute() < minute);
    var current =
        attempts.compute(
            request.getRemoteAddr(),
            (key, v) ->
                v == null || v.minute() != minute
                    ? new Attempts(minute, 1)
                    : new Attempts(minute, v.count() + 1));
    if (current.count() > 10) throw new BusinessException(429, "RATE_LIMITED", "登录尝试过多，请稍后重试");
  }

  @PostMapping("/auth/logout")
  public ApiResponse<?> logout() {
    service.logout(access.current());
    return ApiResponse.ok(Map.of());
  }

  @GetMapping("/profile")
  public ApiResponse<?> profile() {
    return ApiResponse.ok(service.profile(access.current()));
  }

  @PatchMapping("/profile")
  public ApiResponse<?> profile(@Valid @RequestBody IdentityProfileRequest p) {
    return ApiResponse.ok(service.updateProfile(access.current(), p));
  }

  @PostMapping("/profile/change-password")
  public ApiResponse<?> password(@Valid @RequestBody IdentityPasswordRequest p) {
    service.changePassword(access.current(), p.oldPassword(), p.newPassword());
    return ApiResponse.ok(Map.of());
  }

  @GetMapping("/merchant/customers")
  public ApiResponse<?> customers(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String username,
      @RequestParam(required = false) Boolean enabled) {
    return ApiResponse.ok(service.customers(access.current(), page, size, username, enabled));
  }

  @PutMapping("/merchant/customers/{id}/enabled")
  public ApiResponse<?> enabled(@PathVariable long id, @Valid @RequestBody IdentityEnabledRequest p) {
    service.enable(access.current(), id, p.enabled(), p.reason());
    return ApiResponse.ok(Map.of());
  }
}
