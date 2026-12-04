package com.petlife;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.petlife.identity.Access;
import com.petlife.identity.Actor;
import com.petlife.mapper.OrderMapper;
import com.petlife.order.impl.OrderServiceImpl;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrderListQueryTest {
  private final OrderMapper mapper = mock(OrderMapper.class);
  private final Access access = mock(Access.class);
  private final Actor user = new Actor(42, "USER", 0);
  private final LocalDateTime now = LocalDateTime.of(2026, 11, 28, 12, 0);
  private OrderServiceImpl service;

  @BeforeEach
  void setup() {
    service = new OrderServiceImpl(mapper, null, access, null, null, null, null, null);
    when(mapper.currentTime(anyMap())).thenReturn(now);
  }

  private Map<String, Object> row(long id, String status) {
    var row = new LinkedHashMap<String, Object>();
    row.put("id", id);
    row.put("status", status);
    row.put("start_at", now.plusDays(1));
    row.put("payment_deadline", now.plusHours(1));
    return row;
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 10, 100})
  void completedOrdersMustNotQueryReviewsIndividually(int size) {
    var rows = new ArrayList<Map<String, Object>>();
    for (long id = 1; id <= size; id++) rows.add(row(id, "COMPLETED"));
    when(mapper.findOrders(anyMap())).thenReturn(rows);
    when(mapper.countOrders(anyMap())).thenReturn((long) size);
    var result = service.list(user, "COMPLETED", null, null, null, 1, size);
    assertThat(result.get("total")).isEqualTo((long) size);
    assertThat(rows).allSatisfy(item -> assertThat(item.get("allowedActions")).isEqualTo(List.of("REVIEW")));
    verify(mapper, never()).countReviews(anyMap());
    verify(mapper).findReviewedOrderIds(argThat(p -> ((List<?>) p.get("ids")).size() == size));
    verify(mapper).findOrders(argThat(p -> Long.valueOf(42).equals(p.get("u")) && Integer.valueOf(size).equals(p.get("limit"))));
    assertThat(rows).allSatisfy(item -> assertThat(item).doesNotContainKey("review_count"));
  }

  @Test
  void reviewedOrdersCannotBeReviewedAgainAndPageOrderIsPreserved() {
    var first = row(9, "COMPLETED");
    var second = row(3, "COMPLETED");
    var pending = row(7, "PENDING_PAYMENT");
    var rows = List.of(first, second, pending);
    when(mapper.findOrders(anyMap())).thenReturn(rows);
    when(mapper.countOrders(anyMap())).thenReturn(23L);
    when(mapper.findReviewedOrderIds(anyMap())).thenReturn(List.of(9L));
    var result = service.list(user, null, null, null, null, 2, 3);
    assertThat(result.get("items")).isSameAs(rows);
    assertThat(result.get("total")).isEqualTo(23L);
    assertThat(first.get("allowedActions")).isEqualTo(List.of());
    assertThat(second.get("allowedActions")).isEqualTo(List.of("REVIEW"));
    assertThat(pending.get("allowedActions")).isEqualTo(List.of("PAY", "CANCEL"));
    verify(mapper).findReviewedOrderIds(Map.of("ids", List.of(9L, 3L)));
    verify(mapper, never()).countReviews(anyMap());
  }

  @Test
  void emptyPageAndNonCompletedPageSkipReviewQueries() {
    when(mapper.findOrders(anyMap())).thenReturn(List.of(), List.of(row(1, "CANCELLED")));
    service.list(user, null, null, null, null, 1, 10);
    service.list(user, null, null, null, null, 1, 10);
    verify(mapper, never()).findReviewedOrderIds(anyMap());
    verify(mapper, never()).countReviews(anyMap());
  }

  @Test
  void merchantDoesNotQueryReviewEligibility() {
    var row = row(1, "COMPLETED");
    when(mapper.findOrders(anyMap())).thenReturn(List.of(row));
    var merchant = new Actor(1, "MERCHANT", 0);
    service.list(merchant, null, null, null, null, 1, 10);
    assertThat(row.get("allowedActions")).isEqualTo(List.of());
    verify(access).merchant(merchant);
    verify(mapper, never()).findReviewedOrderIds(anyMap());
    verify(mapper, never()).countReviews(anyMap());
  }

  @Test
  void detailRetainsSingleOrderReviewCheck() {
    when(mapper.findOwnedOrder(anyMap())).thenReturn(row(9, "COMPLETED"));
    when(mapper.countReviews(anyMap())).thenReturn(1L, 0L);
    assertThat(service.detail(user, 9).get("allowedActions")).isEqualTo(List.of());
    assertThat(service.detail(user, 9).get("allowedActions")).isEqualTo(List.of("REVIEW"));
    verify(mapper, times(2)).countReviews(Map.of("id", 9L));
    verify(mapper, never()).findReviewedOrderIds(anyMap());
  }
}
