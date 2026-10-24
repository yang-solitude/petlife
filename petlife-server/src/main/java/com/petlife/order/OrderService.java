package com.petlife.order;

import static com.petlife.infrastructure.Database.*;

import com.petlife.booking.BookingService;
import com.petlife.common.BusinessException;
import com.petlife.coupon.CouponService;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.payment.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

@Service
public class OrderService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final BookingService booking;
  private final CouponService coupons;
  private final Idempotency idem;
  private final PaymentGateway gateway;
  private final VerificationTokens tokens;

  public OrderService(
      Database db,
      Transactions tx,
      Access access,
      BookingService booking,
      CouponService coupons,
      Idempotency idem,
      PaymentGateway gateway,
      VerificationTokens tokens) {
    this.db = db;
    this.tx = tx;
    this.access = access;
    this.booking = booking;
    this.coupons = coupons;
    this.idem = idem;
    this.gateway = gateway;
    this.tokens = tokens;
  }

  private record Quote(
      Map<String, Object> pet,
      Map<String, Object> service,
      Map<String, Object> shop,
      Map<String, Object> coupon,
      LocalDateTime now,
      LocalDateTime start,
      LocalDateTime end,
      BigDecimal discount) {}

  private Quote calculate(Actor actor, OrderController.QuoteRequest r, boolean lock) {
    access.user(actor);
    var pet =
        db.one(
            "SELECT * FROM pet_profile WHERE id=:id AND user_id=:u AND deleted_at IS NULL"
                + (lock ? " FOR UPDATE" : ""),
            args("id", r.petId(), "u", actor.id()));
    var shop = db.one("SELECT * FROM shop WHERE id=1" + (lock ? " FOR UPDATE" : ""), Map.of());
    BusinessException.require(
        "OPEN".equals(str(shop, "operation_status")), "SHOP_PAUSED", "本店暂停新预约");
    var service =
        db.one(
            "SELECT s.*,c.name AS category_name FROM service_item s JOIN service_category c ON"
                + " c.id=s.category_id WHERE s.id=:id AND s.shop_id=1"
                + (lock ? " FOR UPDATE" : ""),
            Map.of("id", r.serviceId()));
    booking.eligible(pet, service);
    var now = db.now();
    var start = OrderPolicy.shanghai(r.startAt());
    var end = start.plusMinutes(id(service, "duration_minutes"));
    booking.validateTime(start, end, now);
    var coupon =
        r.userCouponId() == null
            ? null
            : coupons.validate(r.userCouponId(), actor.id(), money(service, "price"), now, lock);
    return new Quote(
        pet,
        service,
        shop,
        coupon,
        now,
        start,
        end,
        coupon == null ? new BigDecimal("0.00") : money(coupon, "discount"));
  }

  public Map<String, Object> quote(Actor actor, OrderController.QuoteRequest r) {
    return tx.run(() -> quoteView(calculate(actor, r, false)));
  }

  private Map<String, Object> quoteView(Quote q) {
    return args(
        "petId",
        id(q.pet, "id"),
        "serviceId",
        id(q.service, "id"),
        "serviceVersion",
        id(q.service, "version"),
        "startAt",
        q.start,
        "endAt",
        q.end,
        "originalAmount",
        money(q.service, "price"),
        "discountAmount",
        q.discount,
        "payableAmount",
        money(q.service, "price").subtract(q.discount),
        "freeCancellationDeadline",
        q.start.minusHours(2),
        "paymentWindowMinutes",
        15,
        "lateArrivalGraceMinutes",
        15,
        "serverTime",
        q.now);
  }

  public Map<String, Object> create(Actor actor, OrderController.Create r, String key) {
    Map<String, Object> result =
        tx.run(
            () ->
                idem.execute(
                    actor,
                    "CREATE_ORDER",
                    key,
                    r,
                    () -> {
                      var request =
                          new OrderController.QuoteRequest(
                              r.petId(), r.serviceId(), r.startAt(), r.userCouponId());
                      // Lock resource rows before quota rows; coupons are locked only after all
                      // time slices.
                      var q =
                          calculate(
                              actor,
                              new OrderController.QuoteRequest(
                                  r.petId(), r.serviceId(), r.startAt(), null),
                              true);
                      BusinessException.require(
                          id(q.service, "version") == r.expectedServiceVersion(),
                          "SERVICE_CHANGED",
                          "服务已修改，请重新确认");
                      BusinessException.require(
                          db.count(
                                  "SELECT COUNT(*) FROM service_order WHERE pet_id=:pet AND"
                                      + " ((status IN"
                                      + " ('PENDING_PAYMENT','PENDING_SERVICE','IN_SERVICE') AND"
                                      + " start_at<:end AND end_at>:start) OR (status='IN_SERVICE'"
                                      + " AND end_at<=:now))",
                                  args(
                                      "pet", r.petId(), "start", q.start, "end", q.end, "now",
                                      q.now))
                              == 0,
                          "PET_BOOKING_OVERLAP",
                          "宠物有冲突预约或正在超时服务");
                      var slots = booking.slots(q.start, q.end, true);
                      BusinessException.require(
                          booking.available(
                              slots, q.start, (int) id(q.service, "duration_minutes")),
                          "SLOT_UNAVAILABLE",
                          "预约时段已满或不连续");
                      var coupon =
                          r.userCouponId() == null
                              ? null
                              : coupons.validate(
                                  r.userCouponId(),
                                  actor.id(),
                                  money(q.service, "price"),
                                  db.now(),
                                  true);
                      q =
                          new Quote(
                              q.pet,
                              q.service,
                              q.shop,
                              coupon,
                              db.now(),
                              q.start,
                              q.end,
                              coupon == null ? new BigDecimal("0.00") : money(coupon, "discount"));
                      booking.validateTime(q.start, q.end, q.now);
                      var original = money(q.service, "price");
                      var payable = original.subtract(q.discount);
                      BusinessException.require(
                          original.compareTo(r.expectedOriginalAmount()) == 0
                              && q.discount.compareTo(r.expectedDiscountAmount()) == 0
                              && payable.compareTo(r.expectedPayableAmount()) == 0,
                          "PRICE_CHANGED",
                          "价格或优惠已变化，请重新确认");
                      var deadline = q.now.plusMinutes(15);
                      if (coupon != null && time(coupon, "valid_to").isBefore(deadline))
                        deadline = time(coupon, "valid_to");
                      var fields =
                          args(
                              "order_no",
                              UUID.randomUUID().toString(),
                              "user_id",
                              actor.id(),
                              "shop_id",
                              1,
                              "pet_id",
                              r.petId(),
                              "service_id",
                              r.serviceId(),
                              "status",
                              "PENDING_PAYMENT",
                              "payment_status",
                              "UNPAID",
                              "capacity_state",
                              "HELD",
                              "start_at",
                              q.start,
                              "end_at",
                              q.end,
                              "payment_deadline",
                              deadline,
                              "created_at",
                              q.now,
                              "shop_name_snapshot",
                              q.shop.get("name"),
                              "shop_address_snapshot",
                              q.shop.get("address"),
                              "shop_phone_snapshot",
                              q.shop.get("contact_phone"),
                              "pet_name_snapshot",
                              q.pet.get("nickname"),
                              "pet_species_snapshot",
                              q.pet.get("species"),
                              "pet_breed_snapshot",
                              q.pet.get("breed"),
                              "pet_birth_date_snapshot",
                              q.pet.get("birth_date"),
                              "pet_weight_snapshot",
                              q.pet.get("weight_kg"),
                              "pet_notes_snapshot",
                              q.pet.get("notes"),
                              "service_name_snapshot",
                              q.service.get("name"),
                              "category_name_snapshot",
                              q.service.get("category_name"),
                              "service_version_snapshot",
                              q.service.get("version"),
                              "duration_minutes_snapshot",
                              q.service.get("duration_minutes"),
                              "original_amount",
                              original,
                              "discount_amount",
                              q.discount,
                              "payable_amount",
                              payable,
                              "user_coupon_id",
                              r.userCouponId(),
                              "user_remark",
                              r.remark());
                      if (coupon != null) {
                        fields.put("coupon_name_snapshot", coupon.get("name"));
                        fields.put("coupon_threshold_snapshot", coupon.get("threshold_amount"));
                        fields.put("coupon_face_value_snapshot", coupon.get("face_value"));
                        fields.put("coupon_valid_to_snapshot", coupon.get("valid_to"));
                      }
                      long id = db.insert("service_order", fields);
                      booking.occupy(id, slots);
                      coupons.lock(coupon, id, actor, q.now);
                      log(id, null, "PENDING_PAYMENT", actor, "下单占位");
                      return args("orderId", id);
                    }));
    return detail(actor, Long.parseLong(result.get("orderId").toString()));
  }

  private Map<String, Object> owned(Actor actor, long id, boolean lock) {
    var p = args("id", id);
    String where = actor.merchant() ? " AND shop_id=1" : " AND user_id=:u";
    if (!actor.merchant()) p.put("u", actor.id());
    return db.one(
        "SELECT * FROM service_order WHERE id=:id" + where + (lock ? " FOR UPDATE" : ""), p);
  }

  public Map<String, Object> detail(Actor actor, long id) {
    if (actor.merchant()) access.merchant(actor);
    var row = new LinkedHashMap<>(owned(actor, id, false));
    row.remove("verification_hash");
    Object ciphertext = row.remove("verification_ciphertext");
    var now = db.now();
    boolean expired =
        (str(row, "status").equals("PENDING_PAYMENT")
                && OrderPolicy.paymentExpired(now, time(row, "payment_deadline")))
            || (str(row, "status").equals("PENDING_SERVICE")
                && OrderPolicy.noShow(now, time(row, "start_at")));
    if (!actor.merchant()
        && "PENDING_SERVICE".equals(str(row, "status"))
        && !expired
        && ciphertext != null) row.put("verificationCode", tokens.decrypt(ciphertext.toString()));
    row.put("orderId", id);
    row.put("serverTime", now);
    row.put("expired", expired);
    row.put("freeCancellationDeadline", time(row, "start_at").minusHours(2));
    row.put(
        "statusLog",
        db.list(
            "SELECT from_status,to_status,actor_role,reason,created_at FROM order_status_log WHERE"
                + " order_id=:id ORDER BY id",
            Map.of("id", id)));
    row.put(
        "payment",
        db.optional(
                "SELECT payment_no,amount,status,paid_at FROM payment_record WHERE order_id=:id",
                Map.of("id", id))
            .orElse(null));
    row.put(
        "refund",
        db.optional(
                "SELECT refund_no,amount,reason,refunded_at FROM refund_record WHERE order_id=:id",
                Map.of("id", id))
            .orElse(null));
    var actions = new ArrayList<String>();
    String state = str(row, "status");
    if (!expired) {
      if (state.equals("PENDING_PAYMENT")) {
        if (!actor.merchant()) actions.add("PAY");
        actions.add("CANCEL");
      }
      if (state.equals("PENDING_SERVICE")) {
        if (actor.merchant() || OrderPolicy.canCancelPaid(now, time(row, "start_at")))
          actions.add("CANCEL");
        if (actor.merchant() && OrderPolicy.canCheckIn(now, time(row, "start_at")))
          actions.add("CHECK_IN");
      }
      if (actor.merchant() && state.equals("IN_SERVICE")) actions.add("COMPLETE");
      if (!actor.merchant()
          && state.equals("COMPLETED")
          && db.count("SELECT COUNT(*) FROM review WHERE order_id=:id", Map.of("id", id)) == 0)
        actions.add("REVIEW");
    }
    row.put("allowedActions", actions);
    return row;
  }

  public Map<String, Object> list(
      Actor actor, String status, LocalDate from, LocalDate to, int page, int size) {
    if (actor.merchant()) access.merchant(actor);
    String where = " FROM service_order WHERE shop_id=1";
    var p = args();
    if (!actor.merchant()) {
      where += " AND user_id=:u";
      p.put("u", actor.id());
    }
    if (status != null) {
      where += " AND status=:status";
      p.put("status", status);
    }
    if (from != null) {
      where += " AND start_at>=:from";
      p.put("from", from.atStartOfDay());
    }
    if (to != null) {
      where += " AND start_at<:to";
      p.put("to", to.plusDays(1).atStartOfDay());
    }
    return db.page(
        "SELECT"
            + " id,order_no,status,payment_status,start_at,end_at,payment_deadline,service_name_snapshot,pet_name_snapshot,original_amount,discount_amount,payable_amount,created_at"
            + where
            + " ORDER BY created_at DESC,id DESC",
        "SELECT COUNT(*)" + where,
        p,
        page,
        size);
  }

  public Map<String, Object> action(Actor actor, long id, String action, String key, String value) {
    Map<String, Object> result =
        tx.run(
            () ->
                idem.execute(
                    actor,
                    action + ":" + id,
                    key,
                    args("value", value),
                    () -> {
                      var order = owned(actor, id, true);
                      if (actor.merchant()) access.merchant(actor);
                      else access.user(actor);
                      db.one(
                          "SELECT id FROM pet_profile WHERE id=:id FOR UPDATE",
                          Map.of("id", id(order, "pet_id")));
                      var now = db.now();
                      if (settle(order, now, actor))
                        return action.equals("NO_SHOW")
                                && str(order, "status").equals("PENDING_SERVICE")
                            ? args("noShowAt", now)
                            : args(
                                "error",
                                str(order, "status").equals("PENDING_PAYMENT")
                                    ? "PAYMENT_EXPIRED"
                                    : "ORDER_STATE_CONFLICT",
                                "message",
                                "订单已按时限结算");
                      if (action.equals("NO_SHOW") && str(order, "status").equals("NO_SHOW"))
                        return args("noShowAt", order.get("no_show_at"));
                      return switch (action) {
                        case "PAY" -> pay(order, actor, now);
                        case "CANCEL" -> cancel(order, actor, now, value);
                        case "CHECK_IN" -> checkIn(order, actor, now, value);
                        case "COMPLETE" -> complete(order, actor, now);
                        case "NO_SHOW" ->
                            throw BusinessException.conflict(
                                "ORDER_STATE_CONFLICT", "尚未达到爽约时限或已终结");
                        default -> throw new IllegalArgumentException("Unknown action");
                      };
                    }));
    // The expired terminal transition has committed before the HTTP error is raised.
    if (result.containsKey("error"))
      throw BusinessException.conflict(
          result.get("error").toString(), result.get("message").toString());
    var detail = detail(actor, id);
    detail.put("actionResult", result);
    return detail;
  }

  private Map<String, Object> pay(Map<String, Object> o, Actor actor, LocalDateTime now) {
    access.user(actor);
    String status = str(o, "status");
    if (Set.of("PENDING_SERVICE", "IN_SERVICE", "COMPLETED", "NO_SHOW").contains(status))
      return paymentResult(id(o, "id"));
    BusinessException.require(status.equals("PENDING_PAYMENT"), "ORDER_STATE_CONFLICT", "订单不可支付");
    var event = gateway.pay(id(o, "id"), money(o, "payable_amount"));
    return recordSuccess(o, actor, now, event);
  }

  private Map<String, Object> recordSuccess(
      Map<String, Object> o, Actor actor, LocalDateTime now, PaymentGateway.Success event) {
    String payload =
        Idempotency.hash(event.orderId() + ":" + event.amount().setScale(2).toPlainString());
    var previous =
        db.optional(
            "SELECT * FROM payment_event WHERE provider='MOCK' AND provider_event_id=:event",
            Map.of("event", event.eventId()));
    if (previous.isPresent()) {
      BusinessException.require(
          payload.equals(str(previous.get(), "payload_hash")),
          "PAYMENT_EVENT_MISMATCH",
          "付款事件载荷不一致");
      return paymentResult(id(o, "id"));
    }
    BusinessException.require(
        event.orderId() == id(o, "id") && event.amount().compareTo(money(o, "payable_amount")) == 0,
        "PAYMENT_EVENT_MISMATCH",
        "付款事件不匹配订单");
    if (!str(o, "status").equals("PENDING_PAYMENT")) return paymentResult(id(o, "id"));
    now = db.now();
    if (OrderPolicy.paymentExpired(now, time(o, "payment_deadline"))) {
      settle(o, now, actor);
      return args("error", "PAYMENT_EXPIRED", "message", "支付已超时");
    }
    coupons.use(o, actor, now);
    now = db.now();
    if (OrderPolicy.paymentExpired(now, time(o, "payment_deadline"))) {
      settle(o, now, actor);
      return args("error", "PAYMENT_EXPIRED", "message", "支付已超时");
    }
    String code = tokens.generate();
    BusinessException.require(
        db.update(
                "UPDATE service_order SET"
                    + " status='PENDING_SERVICE',payment_status='PAID',paid_at=:now,verification_hash=:hash,verification_ciphertext=:cipher"
                    + " WHERE id=:id AND status='PENDING_PAYMENT' AND payment_deadline>:now",
                args(
                    "now",
                    now,
                    "hash",
                    Idempotency.hash(code),
                    "cipher",
                    tokens.encrypt(code),
                    "id",
                    id(o, "id")))
            == 1,
        "ORDER_STATE_CONFLICT",
        "支付状态已变化");
    long payment =
        db.insert(
            "payment_record",
            args(
                "payment_no",
                UUID.randomUUID().toString(),
                "order_id",
                id(o, "id"),
                "user_id",
                id(o, "user_id"),
                "amount",
                event.amount(),
                "status",
                "SUCCESS",
                "paid_at",
                now));
    db.insert(
        "payment_event",
        args(
            "provider",
            "MOCK",
            "provider_event_id",
            event.eventId(),
            "payment_id",
            payment,
            "payload_hash",
            payload,
            "processed_at",
            now));
    log(id(o, "id"), "PENDING_PAYMENT", "PENDING_SERVICE", actor, "模拟支付成功");
    return paymentResult(id(o, "id"));
  }

  /** Internal event entry, deliberately has no public callback HTTP endpoint. */
  public Map<String, Object> acceptMockEvent(Actor actor, PaymentGateway.Success event) {
    var result =
        tx.run(
            () -> {
              var o = owned(actor, event.orderId(), true);
              access.user(actor);
              if (db.count(
                      "SELECT COUNT(*) FROM payment_event WHERE provider='MOCK' AND"
                          + " provider_event_id=:id",
                      Map.of("id", event.eventId()))
                  > 0) return recordSuccess(o, actor, db.now(), event);
              db.one(
                  "SELECT id FROM pet_profile WHERE id=:id FOR UPDATE",
                  Map.of("id", id(o, "pet_id")));
              if (settle(o, db.now(), actor)) return args("error", "PAYMENT_EXPIRED");
              BusinessException.require(
                  !Set.of("CANCELLED", "CLOSED").contains(str(o, "status")),
                  "ORDER_STATE_CONFLICT",
                  "已取消订单不可付款");
              return recordSuccess(o, actor, db.now(), event);
            });
    if (result.containsKey("error")) throw BusinessException.conflict("PAYMENT_EXPIRED", "支付超时");
    return result;
  }

  private Map<String, Object> paymentResult(long orderId) {
    return db.one(
        "SELECT payment_no,amount,paid_at,status FROM payment_record WHERE order_id=:id",
        Map.of("id", orderId));
  }

  private Map<String, Object> cancel(
      Map<String, Object> o, Actor actor, LocalDateTime now, String reason) {
    if ("CANCELLED".equals(str(o, "status"))) return args("cancelledAt", o.get("cancelled_at"));
    BusinessException.require(
        Set.of("PENDING_PAYMENT", "PENDING_SERVICE").contains(str(o, "status")),
        "ORDER_STATE_CONFLICT",
        "订单已不可取消");
    if ("PAID".equals(str(o, "payment_status")) && !actor.merchant())
      BusinessException.require(
          OrderPolicy.canCancelPaid(now, time(o, "start_at")),
          "CANCEL_WINDOW_CLOSED",
          "支付后需在开始前至少2小时取消");
    String payment = "UNPAID";
    if ("PAID".equals(str(o, "payment_status"))) {
      var p = db.one("SELECT * FROM payment_record WHERE order_id=:id", Map.of("id", id(o, "id")));
      String refundNo = gateway.refund(id(o, "id"), money(o, "payable_amount"));
      db.insert(
          "refund_record",
          args(
              "refund_no",
              refundNo,
              "order_id",
              id(o, "id"),
              "payment_id",
              id(p, "id"),
              "amount",
              money(o, "payable_amount"),
              "reason",
              reason,
              "actor_id",
              actor.id(),
              "refunded_at",
              now));
      db.update(
          "UPDATE payment_record SET status='REFUNDED' WHERE id=:id AND status='SUCCESS'",
          Map.of("id", id(p, "id")));
      payment = "REFUNDED";
    }
    terminal(o, "CANCELLED", payment, "cancelled_at", reason, actor, now, true);
    return args("cancelledAt", now, "refunded", payment.equals("REFUNDED"));
  }

  private Map<String, Object> checkIn(
      Map<String, Object> o, Actor actor, LocalDateTime now, String code) {
    access.merchant(actor);
    BusinessException.require(
        tokens.matches(code, str(o, "verification_hash")), "INVALID_VERIFICATION_CODE", "核销凭证错误");
    if (o.get("checked_in_at") != null) return args("checkedInAt", o.get("checked_in_at"));
    BusinessException.require(
        "PENDING_SERVICE".equals(str(o, "status"))
            && OrderPolicy.canCheckIn(now, time(o, "start_at")),
        "ORDER_STATE_CONFLICT",
        "不在核销时间窗或订单不可核销");
    BusinessException.require(
        db.update(
                "UPDATE service_order SET status='IN_SERVICE',checked_in_at=:now WHERE id=:id AND"
                    + " shop_id=1 AND status='PENDING_SERVICE' AND start_at-INTERVAL 30"
                    + " MINUTE<=:now AND start_at+INTERVAL 15 MINUTE>=:now",
                args("now", now, "id", id(o, "id")))
            == 1,
        "ORDER_STATE_CONFLICT",
        "核销状态已变化");
    log(id(o, "id"), "PENDING_SERVICE", "IN_SERVICE", actor, "到店核销");
    return args("checkedInAt", now);
  }

  private Map<String, Object> complete(Map<String, Object> o, Actor actor, LocalDateTime now) {
    access.merchant(actor);
    if ("COMPLETED".equals(str(o, "status"))) return args("completedAt", o.get("completed_at"));
    BusinessException.require(
        "IN_SERVICE".equals(str(o, "status")), "ORDER_STATE_CONFLICT", "只有服务中订单可完成");
    BusinessException.require(
        db.update(
                "UPDATE service_order SET status='COMPLETED',completed_at=:now WHERE id=:id AND"
                    + " shop_id=1 AND status='IN_SERVICE' AND checked_in_at<=:now",
                args("now", now, "id", id(o, "id")))
            == 1,
        "ORDER_STATE_CONFLICT",
        "完成状态已变化");
    log(id(o, "id"), "IN_SERVICE", "COMPLETED", actor, "服务完成");
    return args("completedAt", now);
  }

  private boolean settle(Map<String, Object> o, LocalDateTime now, Actor actor) {
    if ("PENDING_PAYMENT".equals(str(o, "status"))
        && OrderPolicy.paymentExpired(now, time(o, "payment_deadline"))) {
      terminal(o, "CLOSED", "UNPAID", "closed_at", "超时未支付", actor, now, true);
      return true;
    }
    if ("PENDING_SERVICE".equals(str(o, "status"))
        && OrderPolicy.noShow(now, time(o, "start_at"))) {
      terminal(o, "NO_SHOW", "PAID", "no_show_at", "超过到店宽限未核销", actor, now, false);
      return true;
    }
    return false;
  }

  private void terminal(
      Map<String, Object> o,
      String status,
      String payment,
      String timeColumn,
      String reason,
      Actor actor,
      LocalDateTime now,
      boolean returnCoupon) {
    // timeColumn is an internal constant; status and capacity change together to satisfy immediate
    // CHECKs.
    int changed =
        db.update(
            "UPDATE service_order SET"
                + " status=:status,payment_status=:payment,capacity_state='RELEASED',"
                + timeColumn
                + "=:now,cancel_reason=:reason WHERE id=:id AND status=:before AND"
                + " capacity_state='HELD'",
            args(
                "status",
                status,
                "payment",
                payment,
                "now",
                now,
                "reason",
                reason,
                "id",
                id(o, "id"),
                "before",
                str(o, "status")));
    BusinessException.require(changed == 1, "ORDER_STATE_CONFLICT", "订单已改变");
    booking.release(id(o, "id"));
    if (returnCoupon) coupons.release(o, actor, now);
    log(id(o, "id"), str(o, "status"), status, actor, reason);
  }

  public void settleOne(long id) {
    tx.run(
        () -> {
          var found =
              db.optional("SELECT * FROM service_order WHERE id=:id FOR UPDATE", Map.of("id", id));
          if (found.isPresent()) {
            var o = found.get();
            db.one(
                "SELECT id FROM pet_profile WHERE id=:id FOR UPDATE",
                Map.of("id", id(o, "pet_id")));
            settle(o, db.now(), null);
          }
          return null;
        });
  }

  private void log(long order, String from, String to, Actor actor, String reason) {
    db.insert(
        "order_status_log",
        args(
            "order_id",
            order,
            "from_status",
            from,
            "to_status",
            to,
            "actor_id",
            actor == null ? null : actor.id(),
            "actor_role",
            actor == null ? "SYSTEM" : actor.role(),
            "reason",
            reason,
            "trace_id",
            MDC.get("traceId")));
  }
}
