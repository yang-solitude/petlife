package com.petlife.coupon;

import com.petlife.coupon.dto.CouponTemplateRequest;
import com.petlife.identity.Actor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/** Business contract; implementation lives in impl/CouponServiceImpl. */
public interface CouponService {
  Map<String, Object> publicTemplates(int page, int size);

  Map<String, Object> mine(Actor actor, String status, int page, int size);

  Map<String, Object> all(Actor actor, int page, int size);

  Map<String, Object> template(long id, boolean lock);

  Map<String, Object> validate(
      long userCouponId, long userId, BigDecimal original, LocalDateTime now, boolean lock);

  void lock(Map<String, Object> coupon, long orderId, Actor actor, LocalDateTime now);

  void use(Map<String, Object> order, Actor actor, LocalDateTime now);

  void release(Map<String, Object> order, Actor actor, LocalDateTime now);

  Map<String, Object> claim(Actor actor, long templateId, String key);

  Map<String, Object> save(Actor actor, Long id, CouponTemplateRequest p);

  void status(Actor actor, long id, String state);

  void expire();
}
