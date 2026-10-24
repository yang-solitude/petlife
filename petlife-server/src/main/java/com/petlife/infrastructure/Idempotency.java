package com.petlife.infrastructure;

import static com.petlife.infrastructure.Database.*;

import com.fasterxml.jackson.databind.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.Actor;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
public class Idempotency {
  private final Database db;
  private final ObjectMapper json;

  public Idempotency(Database db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  /**
   * INSERT ON DUPLICATE waits for the competing transaction; rollback never leaves an unfinished
   * row.
   */
  public Map<String, Object> execute(
      Actor actor,
      String operation,
      String key,
      Object request,
      Supplier<Map<String, Object>> work) {
    try {
      UUID.fromString(key);
    } catch (Exception e) {
      throw new BusinessException(400, "VALIDATION_ERROR", "Idempotency-Key 必须是 UUID");
    }
    String hash = hash(canonical(request));
    var p = args("actor", actor.id(), "op", operation, "key", key, "hash", hash);
    db.update(
        "INSERT INTO idempotency_record(actor_id,operation,request_key,request_hash)"
            + " VALUES(:actor,:op,:key,:hash) ON DUPLICATE KEY UPDATE id=id",
        p);
    var row =
        db.one(
            "SELECT * FROM idempotency_record WHERE actor_id=:actor AND operation=:op AND"
                + " request_key=:key FOR UPDATE",
            p);
    BusinessException.require(
        hash.equals(str(row, "request_hash")), "IDEMPOTENCY_KEY_REUSED", "同一幂等键不能用于不同参数");
    if (row.get("result_json") != null) {
      try {
        return json.readValue(
            str(row, "result_json"),
            new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
      } catch (Exception ex) {
        throw new IllegalStateException("Invalid stored idempotent result", ex);
      }
    }
    var result = work.get();
    db.update(
        "UPDATE idempotency_record SET result_json=:result WHERE id=:id",
        args("result", canonical(result), "id", id(row, "id")));
    return result;
  }

  private String canonical(Object value) {
    try {
      return json.writer()
          .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
          .writeValueAsString(value);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  public static String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
