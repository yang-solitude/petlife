package com.petlife;

import static org.assertj.core.api.Assertions.*;

import com.petlife.order.OrderPolicy;
import java.time.*;
import org.junit.jupiter.api.Test;

class OrderPolicyTest {
  @Test
  void exactBoundaries() {
    var start = LocalDateTime.of(2026, 10, 24, 10, 0);
    assertThat(OrderPolicy.canCancelPaid(start.minusHours(2), start)).isTrue();
    assertThat(OrderPolicy.canCancelPaid(start.minusHours(2).plusNanos(1), start)).isFalse();
    assertThat(OrderPolicy.paymentExpired(start, start)).isTrue();
    assertThat(OrderPolicy.canCheckIn(start.minusMinutes(30), start)).isTrue();
    assertThat(OrderPolicy.canCheckIn(start.plusMinutes(15), start)).isTrue();
    assertThat(OrderPolicy.noShow(start.plusMinutes(15).plusNanos(1), start)).isTrue();
    assertThatThrownBy(() -> OrderPolicy.shanghai(start.atOffset(ZoneOffset.UTC)))
        .isInstanceOf(com.petlife.common.BusinessException.class);
  }
}
