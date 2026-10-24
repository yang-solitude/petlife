package com.petlife.infrastructure;

import static com.petlife.infrastructure.Database.*;

import com.petlife.identity.Actor;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

@Component
public class Audit {
  private final Database db;

  public Audit(Database db) {
    this.db = db;
  }

  public void log(Actor actor, String action, String target, long id, String reason) {
    db.insert(
        "audit_log",
        args(
            "actor_id",
            actor.id(),
            "action",
            action,
            "target_type",
            target,
            "target_id",
            id,
            "reason",
            reason,
            "trace_id",
            MDC.get("traceId")));
  }
}
