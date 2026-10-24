package com.petlife.order;

import com.petlife.order.dto.*;
import com.petlife.identity.Actor;
import com.petlife.payment.PaymentGateway;
import java.time.LocalDate;
import java.util.Map;

/** Business contract; implementation lives in impl/OrderServiceImpl. */
public interface OrderService {
  Map<String, Object> quote(Actor actor, OrderQuoteRequest r);

  Map<String, Object> create(Actor actor, OrderCreateRequest r, String key);

  Map<String, Object> creationResult(Actor actor, String key);

  Map<String, Object> detail(Actor actor, long id);

  Map<String, Object> list(
      Actor actor, String status, LocalDate from, LocalDate to, String keyword, int page, int size);

  Map<String, Object> action(Actor actor, long id, String action, String key, String value);

  Map<String, Object> acceptMockEvent(Actor actor, PaymentGateway.Success event);

  void settleOne(long id);
}
