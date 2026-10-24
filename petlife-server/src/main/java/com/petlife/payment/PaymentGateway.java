package com.petlife.payment;

import java.math.BigDecimal;

public interface PaymentGateway {
  record Success(String eventId, long orderId, BigDecimal amount) {}

  Success pay(long orderId, BigDecimal amount);

  String refund(long orderId, BigDecimal amount);
}
