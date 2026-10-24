package com.petlife.coupon.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.common.BusinessException;
import com.petlife.coupon.*;
import com.petlife.coupon.dto.*;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.RowValues;
import com.petlife.mapper.CouponMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CouponServiceImpl implements CouponService {
  private final CouponMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final Idempotency idem;
  private final Audit audit;

  public CouponServiceImpl(CouponMapper mapper, Transactions tx, Access access, Idempotency idem, Audit audit) {
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.idem = idem;
    this.audit = audit;
  }

  public Map<String, Object> publicTemplates(int page, int size) {
    return MapperResults.page(args(), page, size, mapper::findPublicTemplates, mapper::countPublicTemplates);
  }

  public Map<String, Object> mine(Actor actor, String status, int page, int size) {
    access.user(actor);
    return MapperResults.page(args("u", actor.id(), "status", status), page, size, mapper::findUserCoupons, mapper::countUserCoupons);
  }

  public Map<String, Object> all(Actor actor, int page, int size) {
    access.merchant(actor);
    return MapperResults.page(args(), page, size, mapper::findTemplates, mapper::countTemplates);
  }

  public Map<String, Object> template(long id, boolean lock) {
    return MapperResults.required(mapper.findTemplate(RowValues.merge(Map.of("id", id), "lock", lock)));
  }

  public Map<String, Object> validate(
      long userCouponId, long userId, BigDecimal original, LocalDateTime now, boolean lock) {
    var c =
        MapperResults.required(mapper.findCouponWithTemplate(args("id", userCouponId, "user", userId)));
    var t = template(id(c, "template_id"), lock);
    if (lock)
      c =
          MapperResults.required(mapper.lockCouponWithTemplate(args("id", userCouponId, "user", userId)));
    if (lock) now = mapper.currentTime(RowValues.args());
    BusinessException.require(
        "AVAILABLE".equals(str(c, "status"))
            && !now.isBefore(time(t, "valid_from"))
            && !now.plusMinutes(1).isAfter(time(t, "valid_to"))
            && original.compareTo(money(t, "threshold_amount")) >= 0,
        "COUPON_UNAVAILABLE",
        "优惠券不可用、未到使用期、临近过期或未达门槛");
    var result = new HashMap<>(t);
    result.put("user_coupon_id", userCouponId);
    result.put("discount", money(t, "face_value").min(original));
    return result;
  }

  public void lock(Map<String, Object> coupon, long orderId, Actor actor, LocalDateTime now) {
    if (coupon == null) return;
    long id = id(coupon, "user_coupon_id");
    BusinessException.require(
        mapper.reserveCoupon(args("order", orderId, "now", now, "id", id, "user", actor.id()))
            == 1,
        "COUPON_UNAVAILABLE",
        "券已被占用");
    log(id, orderId, "LOCK", "AVAILABLE", "LOCKED", actor, now);
  }

  public void use(Map<String, Object> order, Actor actor, LocalDateTime now) {
    if (order.get("user_coupon_id") == null) return;
    var c = locked(order);
    BusinessException.require(
        "LOCKED".equals(str(c, "status"))
            && c.get("locked_order_id") != null
            && id(c, "locked_order_id") == id(order, "id")
            && now.isBefore(time(order, "coupon_valid_to_snapshot")),
        "COUPON_UNAVAILABLE",
        "锁定券已失效");
    mapper.consumeCoupon(args("now", now, "id", id(c, "id"), "order", id(order, "id")));
    log(id(c, "id"), id(order, "id"), "USE", "LOCKED", "USED", actor, now);
  }

  public void release(Map<String, Object> order, Actor actor, LocalDateTime now) {
    if (order.get("user_coupon_id") == null) return;
    var c = locked(order);
    String before = str(c, "status");
    if (!Set.of("LOCKED", "USED").contains(before)
        || c.get("locked_order_id") == null
        || id(c, "locked_order_id") != id(order, "id")) return;
    String after = now.isBefore(time(order, "coupon_valid_to_snapshot")) ? "AVAILABLE" : "EXPIRED";
    mapper.releaseCoupon(args("state", after, "id", id(c, "id"), "order", id(order, "id"), "before", before));
    log(id(c, "id"), id(order, "id"), "RETURN", before, after, actor, now);
  }

  private Map<String, Object> locked(Map<String, Object> order) {
    var c =
        MapperResults.required(mapper.findUserCoupon(Map.of("id", id(order, "user_coupon_id"))));
    template(id(c, "template_id"), true);
    return MapperResults.required(mapper.lockUserCoupon(Map.of("id", id(c, "id"))));
  }

  private void log(
      long coupon,
      long order,
      String action,
      String before,
      String after,
      Actor actor,
      LocalDateTime now) {
    MapperResults.insert(args(
            "user_coupon_id",
            coupon,
            "order_id",
            order,
            "action",
            action,
            "from_status",
            before,
            "to_status",
            after,
            "actor_id",
            actor == null ? null : actor.id(),
            "occurred_at",
            now), mapper::insertCouponUsageLog);
  }

  public Map<String, Object> claim(Actor actor, long templateId, String key) {
    return tx.run(
        () ->
            idem.execute(
                actor,
                "CLAIM:" + templateId,
                key,
                Map.of("templateId", templateId),
                () -> {
                  access.user(actor);
                  var t = template(templateId, true);
                  var now = mapper.currentTime(RowValues.args());
                  BusinessException.require(
                      mapper.countClaims(args("t", templateId, "u", actor.id()))
                          == 0,
                      "COUPON_ALREADY_CLAIMED",
                      "每人限领一张");
                  BusinessException.require(
                      mapper.increaseIssuedCount(args("id", templateId, "now", now))
                          == 1,
                      "COUPON_OUT_OF_STOCK",
                      "未在领取期或券已领完");
                  long id =
                      MapperResults.insert(args(
                              "template_id", templateId, "user_id", actor.id(), "claimed_at", now), mapper::insertUserCoupon);
                  return args("userCouponId", id);
                }));
  }

  public Map<String, Object> save(Actor actor, Long id, CouponTemplateRequest p) {
    return tx.run(
        () -> {
          access.merchant(actor);
          var cf = com.petlife.order.OrderPolicy.shanghai(p.claimFrom());
          var ct = com.petlife.order.OrderPolicy.shanghai(p.claimTo());
          var vf = com.petlife.order.OrderPolicy.shanghai(p.validFrom());
          var vt = com.petlife.order.OrderPolicy.shanghai(p.validTo());
          BusinessException.require(
              cf.isBefore(ct) && vf.isBefore(vt) && ct.isBefore(vt.plusNanos(1)),
              "INVALID_TIME_RANGE",
              "领取和使用窗口无效");
          var fields =
              args(
                  "name",
                  p.name(),
                  "threshold_amount",
                  p.thresholdAmount(),
                  "face_value",
                  p.faceValue(),
                  "total_stock",
                  p.totalStock(),
                  "claim_from",
                  cf,
                  "claim_to",
                  ct,
                  "valid_from",
                  vf,
                  "valid_to",
                  vt);
          long resource;
          if (id == null) resource = MapperResults.insert(fields, mapper::insertCouponTemplate);
          else {
            var old = template(id, true);
            BusinessException.require(
                "DRAFT".equals(str(old, "status")), "ORDER_STATE_CONFLICT", "已发布券规则不可修改");
            resource = id;
            fields.put("id", id);
            mapper.updateTemplate(fields);
          }
          audit.log(actor, "COUPON_SAVE", "coupon_template", resource, p.name());
          return args("templateId", resource);
        });
  }

  public void status(Actor actor, long id, String state) {
    tx.run(
        () -> {
          access.merchant(actor);
          var old = template(id, true);
          String before = str(old, "status");
          BusinessException.require(
              (state.equals("PUBLISHED")
                      && before.equals("DRAFT")
                      && time(old, "valid_to").isAfter(mapper.currentTime(RowValues.args())))
                  || (state.equals("STOPPED") && before.equals("PUBLISHED")),
              "ORDER_STATE_CONFLICT",
              "优惠券状态不允许此操作");
          mapper.updateTemplateStatus(args("state", state, "id", id, "before", before));
          audit.log(actor, "COUPON_STATUS", "coupon_template", id, state);
          return null;
        });
  }

  public void expire() {
    for (var row :
        mapper.findExpiredCoupons(Map.of())) {
      tx.run(
          () -> {
            var template = template(id(row, "template_id"), true);
            var coupon =
                MapperResults.required(mapper.lockExpiringCoupon(Map.of("id", id(row, "id"))));
            var now = mapper.currentTime(RowValues.args());
            if ("AVAILABLE".equals(str(coupon, "status"))
                && !now.isBefore(time(template, "valid_to"))) {
              mapper.markExpired(Map.of("id", id(row, "id")));
              MapperResults.insert(args(
                      "user_coupon_id",
                      id(row, "id"),
                      "action",
                      "EXPIRE",
                      "from_status",
                      "AVAILABLE",
                      "to_status",
                      "EXPIRED",
                      "occurred_at",
                      now), mapper::insertCouponUsageLog);
            }
            return null;
          });
    }
  }
}
