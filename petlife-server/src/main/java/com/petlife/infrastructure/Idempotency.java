package com.petlife.infrastructure;

import static com.petlife.infrastructure.RowValues.*;
import com.fasterxml.jackson.databind.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.Actor;
import com.petlife.infrastructure.MapperResults;
import com.petlife.mapper.IdempotencyMapper;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
public class Idempotency {
  private final IdempotencyMapper mapper;
  private final ObjectMapper json;

  public Idempotency(IdempotencyMapper mapper, ObjectMapper json) {
    this.mapper = mapper;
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
    mapper.claimRequest(p);
    var row =
        MapperResults.required(mapper.lockRequest(p));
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
    mapper.saveResult(args("result", canonical(result), "id", id(row, "id")));
    return result;
  }

  public Map<String, Object> findResult(Actor actor, String operation, String key) {
    try {
      UUID.fromString(key);
    } catch (Exception e) {
      throw new BusinessException(400, "VALIDATION_ERROR", "Idempotency-Key 必须是 UUID");
    }
    var row = mapper.findRequest(args("actor", actor.id(), "op", operation, "key", key));
    if (row == null || row.get("result_json") == null) return null;
    try {
      return json.readValue(str(row, "result_json"),
          new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
    } catch (Exception ex) {
      throw new IllegalStateException("Invalid stored idempotent result", ex);
    }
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
