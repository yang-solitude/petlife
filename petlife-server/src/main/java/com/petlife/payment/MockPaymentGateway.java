package com.petlife.payment;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.*;
import org.springframework.stereotype.Component;

/** Local deterministic success only: never used to represent external money movement. */
@Component
public class MockPaymentGateway implements PaymentGateway {
  public MockPaymentGateway(Environment env, @Value("${petlife.payment-mode}") String mode) {
    if (!"mock".equals(mode) || !env.acceptsProfiles(Profiles.of("dev", "test")))
      throw new IllegalStateException(
          "Only dev/test mock payment is implemented; configure a real gateway before other"
              + " environments");
  }

  public Success pay(long orderId, BigDecimal amount) {
    return new Success("mock:" + orderId, orderId, amount);
  }

  public String refund(long orderId, BigDecimal amount) {
    return UUID.randomUUID().toString();
  }
}
