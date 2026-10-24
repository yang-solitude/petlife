package com.petlife.identity;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.storage.AssetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class IdentityController {
  public record Registration(
      @NotBlank @Pattern(regexp = "[a-z0-9_]{4,32}") String username,
      @NotBlank String password,
      @NotBlank @Size(max = 40) String nickname) {}

  public record Login(
      @NotBlank @Size(max = 32) String username, @NotBlank @Size(max = 64) String password) {}

  public record Password(@NotBlank String oldPassword, @NotBlank String newPassword) {}

  public record Profile(
      @NotBlank @Size(max = 40) String nickname,
      @Size(max = 20) String phone,
      Long avatarAssetId) {}

  public record Enabled(@NotNull Boolean enabled, @NotBlank @Size(max = 500) String reason) {}

  private final IdentityService service;
  private final Access access;
  private final Database db;
  private final Transactions tx;
  private final AssetService assets;

  private record Attempts(long minute, int count) {}

  private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();

  public IdentityController(
      IdentityService service, Access access, Database db, Transactions tx, AssetService assets) {
    this.service = service;
    this.access = access;
    this.db = db;
    this.tx = tx;
    this.assets = assets;
  }

  @PostMapping("/auth/register")
  public ApiResponse<?> register(@Valid @RequestBody Registration r) {
    return ApiResponse.ok(service.register(r.username(), r.password(), r.nickname()));
  }

  @PostMapping("/auth/login")
  public ApiResponse<?> login(@Valid @RequestBody Login r, HttpServletRequest request) {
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
    return ApiResponse.ok(service.login(r.username(), r.password()));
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
  public ApiResponse<?> profile(@Valid @RequestBody Profile p) {
    var actor = access.current();
    return ApiResponse.ok(
        tx.run(
            () -> {
              access.lock(actor);
              assets.bind(actor, p.avatarAssetId(), "AVATAR", true);
              db.update(
                  "UPDATE account SET nickname=:nickname,phone=:phone,avatar_asset_id=:avatar WHERE"
                      + " id=:id",
                  args(
                      "nickname",
                      p.nickname(),
                      "phone",
                      p.phone(),
                      "avatar",
                      p.avatarAssetId(),
                      "id",
                      actor.id()));
              return service.profile(actor);
            }));
  }

  @PostMapping("/profile/change-password")
  public ApiResponse<?> password(@Valid @RequestBody Password p) {
    service.changePassword(access.current(), p.oldPassword(), p.newPassword());
    return ApiResponse.ok(Map.of());
  }

  @GetMapping("/merchant/customers")
  public ApiResponse<?> customers(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String username,
      @RequestParam(required = false) Boolean enabled) {
    access.merchant(access.current());
    String where = " FROM account WHERE role='USER'";
    var p = args();
    if (username != null) {
      where += " AND username LIKE :name";
      p.put("name", "%" + username + "%");
    }
    if (enabled != null) {
      where += " AND enabled=:enabled";
      p.put("enabled", enabled);
    }
    return ApiResponse.ok(
        db.page(
            "SELECT id,username,nickname,enabled,created_at" + where + " ORDER BY id DESC",
            "SELECT COUNT(*)" + where,
            p,
            page,
            size));
  }

  @PutMapping("/merchant/customers/{id}/enabled")
  public ApiResponse<?> enabled(@PathVariable long id, @Valid @RequestBody Enabled p) {
    service.enable(access.current(), id, p.enabled(), p.reason());
    return ApiResponse.ok(Map.of());
  }
}
