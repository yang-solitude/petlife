package com.petlife.infrastructure;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.identity.Actor;
import com.petlife.infrastructure.MapperResults;
import com.petlife.mapper.AuditMapper;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

@Component
public class Audit {
  private final AuditMapper mapper;

  public Audit(AuditMapper mapper) {
    this.mapper = mapper;
  }

  public void log(Actor actor, String action, String target, long id, String reason) {
    MapperResults.insert(args(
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
            MDC.get("traceId")), mapper::insertAuditLog);
  }
}
