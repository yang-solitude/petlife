package com.petlife.identity;

import static com.petlife.infrastructure.Database.*;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.petlife.common.BusinessException;
import com.petlife.infrastructure.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
public class IdentityService {
  private final AccountMapper accounts;
  private final PasswordEncoder passwords;
  private final JwtEncoder encoder;
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final Audit audit;

  public IdentityService(
      AccountMapper accounts,
      PasswordEncoder passwords,
      JwtEncoder encoder,
      Database db,
      Transactions tx,
      Access access,
      Audit audit) {
    this.accounts = accounts;
    this.passwords = passwords;
    this.encoder = encoder;
    this.db = db;
    this.tx = tx;
    this.access = access;
    this.audit = audit;
  }

  public Map<String, Object> register(String username, String password, String nickname) {
    validPassword(password);
    return tx.run(
        () -> {
          var a = new Account();
          a.setUsername(username);
          a.setPasswordHash(passwords.encode(password));
          a.setNickname(nickname);
          a.setRole("USER");
          a.setEnabled(true);
          a.setTokenVersion(0);
          accounts.insert(a);
          return args("accountId", a.getId());
        });
  }

  public Map<String, Object> login(String username, String password) {
    var a =
        accounts.selectOne(new LambdaQueryWrapper<Account>().eq(Account::getUsername, username));
    if (a == null || !passwords.matches(password, a.getPasswordHash()) || !a.getEnabled())
      throw new BusinessException(401, "UNAUTHENTICATED", "账号或密码错误");
    var now = Instant.now();
    var claims =
        JwtClaimsSet.builder()
            .issuer("petlife")
            .audience(List.of("petlife"))
            .subject(a.getId().toString())
            .issuedAt(now)
            .expiresAt(now.plusSeconds(7200))
            .id(UUID.randomUUID().toString())
            .claim("role", a.getRole())
            .claim("tokenVersion", a.getTokenVersion())
            .build();
    return args(
        "accessToken",
        encoder
            .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue(),
        "expiresIn",
        7200,
        "account",
        args("id", a.getId(), "nickname", a.getNickname(), "role", a.getRole()));
  }

  public Map<String, Object> profile(Actor actor) {
    return db.one(
        "SELECT id,username,nickname,phone,avatar_asset_id,role FROM account WHERE id=:id",
        Map.of("id", actor.id()));
  }

  public void logout(Actor actor) {
    tx.run(
        () -> {
          db.one("SELECT id FROM account WHERE id=:id FOR UPDATE", Map.of("id", actor.id()));
          access.lock(actor);
          db.update(
              "UPDATE account SET token_version=token_version+1 WHERE id=:id",
              Map.of("id", actor.id()));
          return null;
        });
  }

  public void changePassword(Actor actor, String oldPassword, String newPassword) {
    validPassword(newPassword);
    tx.run(
        () -> {
          db.one("SELECT id FROM account WHERE id=:id FOR UPDATE", Map.of("id", actor.id()));
          access.lock(actor);
          var a = accounts.selectById(actor.id());
          if (!passwords.matches(oldPassword, a.getPasswordHash()))
            throw new BusinessException(400, "VALIDATION_ERROR", "原密码错误");
          db.update(
              "UPDATE account SET password_hash=:hash,token_version=token_version+1 WHERE id=:id",
              args("hash", passwords.encode(newPassword), "id", actor.id()));
          return null;
        });
  }

  public void enable(Actor actor, long id, boolean enabled, String reason) {
    tx.run(
        () -> {
          access.merchant(actor);
          db.one(
              "SELECT id FROM account WHERE id=:id AND role='USER' FOR UPDATE", Map.of("id", id));
          db.update(
              "UPDATE account SET enabled=:enabled,token_version=token_version+1 WHERE id=:id AND"
                  + " role='USER'",
              args("enabled", enabled, "id", id));
          audit.log(actor, "CUSTOMER_ENABLED", "account", id, reason);
          return null;
        });
  }

  public static void validPassword(String password) {
    if (password == null
        || password.length() < 8
        || password.length() > 64
        || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new BusinessException(400, "VALIDATION_ERROR", "密码需 8～64 字符且 UTF-8 不超过 72 字节");
  }
}
