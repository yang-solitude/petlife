package com.petlife.coupon;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CouponService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final Idempotency idem;
  private final Audit audit;

  public CouponService(Database db, Transactions tx, Access access, Idempotency idem, Audit audit) {
    this.db = db;
    this.tx = tx;
    this.access = access;
    this.idem = idem;
    this.audit = audit;
  }

  public Map<String, Object> template(long id, boolean lock) {
    return db.one(
        "SELECT * FROM coupon_template WHERE id=:id" + (lock ? " FOR UPDATE" : ""),
        Map.of("id", id));
  }

  public Map<String, Object> validate(
      long userCouponId, long userId, BigDecimal original, LocalDateTime now, boolean lock) {
    var c =
        db.one(
            "SELECT * FROM user_coupon WHERE id=:id AND user_id=:user",
            args("id", userCouponId, "user", userId));
    var t = template(id(c, "template_id"), lock);
    if (lock)
      c =
          db.one(
              "SELECT * FROM user_coupon WHERE id=:id AND user_id=:user FOR UPDATE",
              args("id", userCouponId, "user", userId));
    if (lock) now = db.now();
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
        db.update(
                "UPDATE user_coupon SET status='LOCKED',locked_order_id=:order,locked_at=:now WHERE"
                    + " id=:id AND user_id=:user AND status='AVAILABLE'",
                args("order", orderId, "now", now, "id", id, "user", actor.id()))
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
    db.update(
        "UPDATE user_coupon SET status='USED',used_at=:now WHERE id=:id AND locked_order_id=:order"
            + " AND status='LOCKED'",
        args("now", now, "id", id(c, "id"), "order", id(order, "id")));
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
    db.update(
        "UPDATE user_coupon SET status=:state,locked_order_id=NULL,locked_at=NULL,used_at=NULL"
            + " WHERE id=:id AND locked_order_id=:order AND status=:before",
        args("state", after, "id", id(c, "id"), "order", id(order, "id"), "before", before));
    log(id(c, "id"), id(order, "id"), "RETURN", before, after, actor, now);
  }

  private Map<String, Object> locked(Map<String, Object> order) {
    var c =
        db.one("SELECT * FROM user_coupon WHERE id=:id", Map.of("id", id(order, "user_coupon_id")));
    template(id(c, "template_id"), true);
    return db.one("SELECT * FROM user_coupon WHERE id=:id FOR UPDATE", Map.of("id", id(c, "id")));
  }

  private void log(
      long coupon,
      long order,
      String action,
      String before,
      String after,
      Actor actor,
      LocalDateTime now) {
    db.insert(
        "coupon_usage_log",
        args(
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
            now));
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
                  var now = db.now();
                  BusinessException.require(
                      db.count(
                              "SELECT COUNT(*) FROM user_coupon WHERE template_id=:t AND"
                                  + " user_id=:u",
                              args("t", templateId, "u", actor.id()))
                          == 0,
                      "COUPON_ALREADY_CLAIMED",
                      "每人限领一张");
                  BusinessException.require(
                      db.update(
                              "UPDATE coupon_template SET issued_count=issued_count+1 WHERE id=:id"
                                  + " AND status='PUBLISHED' AND claim_from<=:now AND claim_to>:now"
                                  + " AND issued_count<total_stock",
                              args("id", templateId, "now", now))
                          == 1,
                      "COUPON_OUT_OF_STOCK",
                      "未在领取期或券已领完");
                  long id =
                      db.insert(
                          "user_coupon",
                          args(
                              "template_id", templateId, "user_id", actor.id(), "claimed_at", now));
                  return args("userCouponId", id);
                }));
  }

  public Map<String, Object> save(Actor actor, Long id, CouponController.Template p) {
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
          if (id == null) resource = db.insert("coupon_template", fields);
          else {
            var old = template(id, true);
            BusinessException.require(
                "DRAFT".equals(str(old, "status")), "ORDER_STATE_CONFLICT", "已发布券规则不可修改");
            resource = id;
            fields.put("id", id);
            db.update(
                "UPDATE coupon_template SET"
                    + " name=:name,threshold_amount=:threshold_amount,face_value=:face_value,total_stock=:total_stock,claim_from=:claim_from,claim_to=:claim_to,valid_from=:valid_from,valid_to=:valid_to"
                    + " WHERE id=:id AND status='DRAFT'",
                fields);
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
                      && time(old, "valid_to").isAfter(db.now()))
                  || (state.equals("STOPPED") && before.equals("PUBLISHED")),
              "ORDER_STATE_CONFLICT",
              "优惠券状态不允许此操作");
          db.update(
              "UPDATE coupon_template SET status=:state WHERE id=:id AND status=:before",
              args("state", state, "id", id, "before", before));
          audit.log(actor, "COUPON_STATUS", "coupon_template", id, state);
          return null;
        });
  }

  public void expire() {
    for (var row :
        db.list(
            "SELECT u.id,u.template_id FROM user_coupon u JOIN coupon_template t ON"
                + " t.id=u.template_id WHERE u.status='AVAILABLE' AND"
                + " t.valid_to<=CURRENT_TIMESTAMP(3) ORDER BY u.id LIMIT 100",
            Map.of())) {
      tx.run(
          () -> {
            var template = template(id(row, "template_id"), true);
            var coupon =
                db.one(
                    "SELECT * FROM user_coupon WHERE id=:id FOR UPDATE",
                    Map.of("id", id(row, "id")));
            var now = db.now();
            if ("AVAILABLE".equals(str(coupon, "status"))
                && !now.isBefore(time(template, "valid_to"))) {
              db.update(
                  "UPDATE user_coupon SET status='EXPIRED' WHERE id=:id AND status='AVAILABLE'",
                  Map.of("id", id(row, "id")));
              db.insert(
                  "coupon_usage_log",
                  args(
                      "user_coupon_id",
                      id(row, "id"),
                      "action",
                      "EXPIRE",
                      "from_status",
                      "AVAILABLE",
                      "to_status",
                      "EXPIRED",
                      "occurred_at",
                      now));
            }
            return null;
          });
    }
  }
}
