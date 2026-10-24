package com.petlife.order;

import com.petlife.common.BusinessException;
import java.time.*;

/** Pure boundary rules, shared by command handlers and UI action projections. */
public final class OrderPolicy {
  private OrderPolicy() {}

  public static boolean paymentExpired(LocalDateTime now, LocalDateTime deadline) {
    return !now.isBefore(deadline);
  }

  public static boolean noShow(LocalDateTime now, LocalDateTime start) {
    return now.isAfter(start.plusMinutes(15));
  }

  public static boolean canCancelPaid(LocalDateTime now, LocalDateTime start) {
    return !now.isAfter(start.minusHours(2));
  }

  public static boolean canCheckIn(LocalDateTime now, LocalDateTime start) {
    return !now.isBefore(start.minusMinutes(30)) && !noShow(now, start);
  }

  public static LocalDateTime shanghai(OffsetDateTime value) {
    if (!value.getOffset().equals(ZoneOffset.ofHours(8)))
      throw new BusinessException(400, "INVALID_TIME_RANGE", "请使用 +08:00 时间");
    return value.toLocalDateTime();
  }
}
