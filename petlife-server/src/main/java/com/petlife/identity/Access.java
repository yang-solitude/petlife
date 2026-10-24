package com.petlife.identity;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.infrastructure.Database;
import java.util.Map;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class Access {
  private final Database db;

  public Access(Database db) {
    this.db = db;
  }

  public Actor current() {
    var auth = (JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication();
    return new Actor(
        Long.parseLong(auth.getToken().getSubject()),
        auth.getToken().getClaimAsString("role"),
        ((Number) auth.getToken().getClaim("tokenVersion")).intValue());
  }

  public void lock(Actor actor) {
    var row =
        db.one(
            "SELECT id,role,enabled,token_version FROM account WHERE id=:id FOR SHARE",
            Map.of("id", actor.id()));
    if (!bool(row, "enabled")
        || id(row, "token_version") != actor.tokenVersion()
        || !actor.role().equals(str(row, "role")))
      throw new BusinessException(401, "TOKEN_REVOKED", "登录已失效");
    if (actor.merchant()
        && db.count(
                "SELECT COUNT(*) FROM shop WHERE id=1 AND owner_account_id=:id",
                Map.of("id", actor.id()))
            != 1) throw new BusinessException(403, "FORBIDDEN", "无本店经营权限");
  }

  public void merchant(Actor actor) {
    if (!actor.merchant()) throw new BusinessException(403, "FORBIDDEN", "需要经营者权限");
    lock(actor);
  }

  public void user(Actor actor) {
    if (!"USER".equals(actor.role())) throw new BusinessException(403, "FORBIDDEN", "需要顾客权限");
    lock(actor);
  }
}
