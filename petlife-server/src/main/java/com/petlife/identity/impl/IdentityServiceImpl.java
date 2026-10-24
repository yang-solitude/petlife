package com.petlife.identity.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.common.BusinessException;
import com.petlife.entity.Account;
import com.petlife.identity.*;
import com.petlife.identity.dto.*;
import com.petlife.identity.vo.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.mapper.AccountMapper;
import com.petlife.mapper.IdentityMapper;
import java.time.Instant;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
public class IdentityServiceImpl implements IdentityService {
  private final AccountMapper accounts;
  private final PasswordEncoder passwords;
  private final JwtEncoder encoder;
  private final IdentityMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final Audit audit;
  private final com.petlife.infrastructure.storage.AssetService assets;

  public IdentityServiceImpl(
      AccountMapper accounts,
      PasswordEncoder passwords,
      JwtEncoder encoder,
      IdentityMapper mapper,
      Transactions tx,
      Access access,
      Audit audit, com.petlife.infrastructure.storage.AssetService assets) {
    this.accounts = accounts;
    this.passwords = passwords;
    this.encoder = encoder;
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.audit = audit;
    this.assets = assets;
  }

  public RegistrationResult register(String username, String password, String nickname) {
    PasswordPolicy.validate(password);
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
          return new RegistrationResult(a.getId());
        });
  }

  public LoginResult login(String username, String password) {
    return login(username, password, "USER");
  }

  public LoginResult merchantLogin(String username, String password) {
    return login(username, password, "MERCHANT");
  }

  private LoginResult login(String username, String password, String expectedRole) {
    var a =
        accounts.findByUsername(username);
    if (a == null || !passwords.matches(password, a.getPasswordHash()) || !a.getEnabled())
      throw new BusinessException(401, "UNAUTHENTICATED", "账号或密码错误");
    if (!expectedRole.equals(a.getRole()))
      throw new BusinessException(403, "LOGIN_ROLE_MISMATCH", expectedRole.equals("MERCHANT") ? "该账号不是店长，请使用顾客登录" : "这是店长账号，请选择“我是店长”登录");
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
    return new LoginResult(
        encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue(),
        7200, new LoginResult.AccountSummary(a.getId(), a.getNickname(), a.getRole()));
  }

  public AccountProfile profile(Actor actor) {
    return MapperResults.required(mapper.findProfile(Map.of("id", actor.id())));
  }

  public AccountProfile updateProfile(Actor actor, IdentityProfileRequest p) {

    return tx.run(
            () -> {
              access.lock(actor);
              assets.bind(actor, p.avatarAssetId(), "AVATAR", true);
              mapper.updateProfile(args(
                      "nickname",
                      p.nickname(),
                      "phone",
                      p.phone(),
                      "avatar",
                      p.avatarAssetId(),
                      "id",
                      actor.id()));
              return profile(actor);
            });
  }

  public void logout(Actor actor) {
    tx.run(
        () -> {
          MapperResults.required(mapper.lockAccount(Map.of("id", actor.id())));
          access.lock(actor);
          mapper.incrementTokenVersion(Map.of("id", actor.id()));
          return null;
        });
  }

  public void changePassword(Actor actor, String oldPassword, String newPassword) {
    PasswordPolicy.validate(newPassword);
    tx.run(
        () -> {
          MapperResults.required(mapper.lockAccountForPasswordChange(Map.of("id", actor.id())));
          access.lock(actor);
          var a = accounts.selectById(actor.id());
          if (!passwords.matches(oldPassword, a.getPasswordHash()))
            throw new BusinessException(400, "VALIDATION_ERROR", "原密码错误");
          mapper.updatePassword(args("hash", passwords.encode(newPassword), "id", actor.id()));
          return null;
        });
  }

  public Map<String, Object> customers(Actor actor, int page, int size, String username, Boolean enabled) {
    access.merchant(actor);
    return MapperResults.page(args("name", username == null ? null : "%" + username + "%", "enabled", enabled), page, size, mapper::findCustomers, mapper::countCustomers);
  }

  public void enable(Actor actor, long id, boolean enabled, String reason) {
    tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockCustomer(Map.of("id", id)));
          mapper.updateCustomerEnabled(args("enabled", enabled, "id", id));
          audit.log(actor, "CUSTOMER_ENABLED", "account", id, reason);
          return null;
        });
  }

}
