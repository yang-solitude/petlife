package com.petlife.infrastructure;

import com.petlife.common.BusinessException;
import java.util.*;
import java.util.function.*;

/** Result handling only; SQL and database access belong to mapper interfaces. */
public final class MapperResults {
  private MapperResults() {}
  public static <T> T required(T row) {
    if (row == null) throw BusinessException.missing();
    return row;
  }
  public static long insert(Map<String, ?> values, ToIntFunction<Map<String, Object>> insert) {
    var parameters = new LinkedHashMap<String, Object>(values);
    insert.applyAsInt(parameters);
    return ((Number) parameters.get("id")).longValue();
  }
  public static Map<String, Object> page(Map<String, ?> values, int page, int size, Function<Map<String, Object>, List<Map<String, Object>>> select, ToLongFunction<Map<String, Object>> count) {
    if (page < 1 || size < 1 || size > 100) throw new BusinessException(400, "VALIDATION_ERROR", "分页参数错误");
    var parameters = RowValues.merge(values, "limit", size, "offset", ((long) page - 1) * size);
    return RowValues.args("items", select.apply(parameters), "total", count.applyAsLong(parameters), "page", page, "size", size);
  }
}
