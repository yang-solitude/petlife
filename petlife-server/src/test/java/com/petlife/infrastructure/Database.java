package com.petlife.infrastructure;

import com.petlife.common.BusinessException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.stereotype.Component;

/** Explicit, bound-parameter SQL for transaction/locking operations; never accepts client SQL. */
@org.springframework.boot.test.context.TestComponent
public class Database {
  private final NamedParameterJdbcTemplate jdbc;
  private final DataSource source;
  private final java.util.concurrent.ConcurrentHashMap<String, SimpleJdbcInsert> inserters =
      new java.util.concurrent.ConcurrentHashMap<>();

  public Database(DataSource source) {
    this.source = source;
    this.jdbc = new NamedParameterJdbcTemplate(source);
  }

  public Map<String, Object> one(String sql, Map<String, ?> args) {
    var rows = list(sql, args);
    if (rows.isEmpty()) throw BusinessException.missing();
    return rows.get(0);
  }

  public Optional<Map<String, Object>> optional(String sql, Map<String, ?> args) {
    return list(sql, args).stream().findFirst();
  }

  public List<Map<String, Object>> list(String sql, Map<String, ?> args) {
    return jdbc.queryForList(sql, args);
  }

  public int update(String sql, Map<String, ?> args) {
    return jdbc.update(sql, args);
  }

  public long count(String sql, Map<String, ?> args) {
    return jdbc.queryForObject(sql, args, Long.class);
  }

  public long insert(String table, Map<String, ?> values) {
    String signature = table + ":" + String.join(",", values.keySet());
    return inserters
        .computeIfAbsent(
            signature,
            key ->
                new SimpleJdbcInsert(source)
                    .withTableName(table)
                    .usingGeneratedKeyColumns("id")
                    .usingColumns(values.keySet().toArray(String[]::new)))
        .executeAndReturnKey(values)
        .longValue();
  }

  public LocalDateTime now() {
    return jdbc.getJdbcTemplate()
        .queryForObject("SELECT CURRENT_TIMESTAMP(3)", LocalDateTime.class);
  }

  public static Map<String, Object> args(Object... pairs) {
    Map<String, Object> result = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
    return result;
  }

  public static long id(Map<String, Object> row, String key) {
    return ((Number) row.get(key)).longValue();
  }

  public static String str(Map<String, Object> row, String key) {
    return Objects.toString(row.get(key), null);
  }

  public static boolean bool(Map<String, Object> row, String key) {
    var value = row.get(key);
    return value instanceof Boolean b ? b : value instanceof Number n && n.intValue() != 0;
  }

  public static BigDecimal money(Map<String, Object> row, String key) {
    return (BigDecimal) row.get(key);
  }

  public static LocalDateTime time(Map<String, Object> row, String key) {
    var value = row.get(key);
    if (value == null) return null;
    return value instanceof Timestamp t ? t.toLocalDateTime() : (LocalDateTime) value;
  }

  public Map<String, Object> page(
      String select, String count, Map<String, Object> params, int page, int size) {
    if (page < 1 || size < 1 || size > 100)
      throw new BusinessException(400, "VALIDATION_ERROR", "分页参数错误");
    var bound = new HashMap<>(params);
    bound.put("limit", size);
    bound.put("offset", ((long) page - 1) * size);
    return args(
        "items",
        list(select + " LIMIT :limit OFFSET :offset", bound),
        "total",
        count(count, params),
        "page",
        page,
        "size",
        size);
  }
}
