package com.petlife.infrastructure;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;

/** Value conversions shared by business logic; contains no database access. */
public final class RowValues {
  private RowValues() {}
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

  public static Map<String, Object> merge(Map<String, ?> source, Object... pairs) {
    var result = new LinkedHashMap<String, Object>(source);
    result.putAll(args(pairs));
    return result;
  }
}
