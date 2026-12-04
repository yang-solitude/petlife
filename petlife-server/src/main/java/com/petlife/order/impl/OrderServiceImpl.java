package com.petlife.order.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.booking.BookingService;
import com.petlife.common.BusinessException;
import com.petlife.coupon.CouponService;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.RowValues;
import com.petlife.mapper.OrderMapper;
import com.petlife.order.*;
import com.petlife.order.dto.*;
import com.petlife.payment.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.Optional;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

@Service
public class OrderServiceImpl implements OrderService {
  private final OrderMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final BookingService booking;
  private final CouponService coupons;
  private final Idempotency idem;
  private final PaymentGateway gateway;
  private final VerificationTokens tokens;

  public OrderServiceImpl(
      OrderMapper mapper,
      Transactions tx,
      Access access,
      BookingService booking,
      CouponService coupons,
      Idempotency idem,
      PaymentGateway gateway,
      VerificationTokens tokens) {
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.booking = booking;
    this.coupons = coupons;
    this.idem = idem;
    this.gateway = gateway;
    this.tokens = tokens;
  }

  public Map<String, Object> creationResult(Actor actor, String key) {
    access.user(actor);
    var result = idem.findResult(actor, "CREATE_ORDER", key);
    if (result == null) throw new BusinessException(404, "RESOURCE_NOT_FOUND", "尚未查询到已提交的订单，请使用原提交编号重试");
    return detail(actor, id(result, "orderId"));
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

  private Quote calculate(Actor actor, OrderQuoteRequest r, boolean lock) {
    access.user(actor);
    var pet =
        MapperResults.required(mapper.findOwnedPet(RowValues.merge(args("id", r.petId(), "u", actor.id()), "lock", lock)));
    var shop = MapperResults.required(mapper.findShop(RowValues.merge(Map.of(), "lock", lock)));
    BusinessException.require(
        "OPEN".equals(str(shop, "operation_status")), "SHOP_PAUSED", "本店暂停新预约");
    var service =
        MapperResults.required(mapper.findServiceWithCategory(RowValues.merge(Map.of("id", r.serviceId()), "lock", lock)));
    booking.eligible(pet, service);
    var now = mapper.currentTime(RowValues.args());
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

  public Map<String, Object> quote(Actor actor, OrderQuoteRequest r) {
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

  public Map<String, Object> create(Actor actor, OrderCreateRequest r, String key) {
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
                          new OrderQuoteRequest(
                              r.petId(), r.serviceId(), r.startAt(), r.userCouponId());
                      // Lock resource rows before quota rows; coupons are locked only after all
                      // time slices.
                      var q =
                          calculate(
                              actor,
                              new OrderQuoteRequest(
                                  r.petId(), r.serviceId(), r.startAt(), null),
                              true);
                      BusinessException.require(
                          id(q.service, "version") == r.expectedServiceVersion(),
                          "SERVICE_CHANGED",
                          "服务已修改，请重新确认");
                      BusinessException.require(
                          mapper.countOverlappingOrders(args(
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
                                  mapper.currentTime(RowValues.args()),
                                  true);
                      q =
                          new Quote(
                              q.pet,
                              q.service,
                              q.shop,
                              coupon,
                              mapper.currentTime(RowValues.args()),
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
                      long id = MapperResults.insert(fields, mapper::insertServiceOrder);
                      booking.occupy(id, slots);
                      coupons.lock(coupon, id, actor, q.now);
                      log(id, null, "PENDING_PAYMENT", actor, "下单占位");
                      return args("orderId", id);
                    }));
    return detail(actor, Long.parseLong(result.get("orderId").toString()));
  }

  private Map<String, Object> owned(Actor actor, long id, boolean lock) {
    return MapperResults.required(mapper.findOwnedOrder(args("id", id, "merchant", actor.merchant(), "u", actor.id(), "lock", lock)));
  }

  public Map<String, Object> detail(Actor actor, long id) {
    if (actor.merchant()) access.merchant(actor);
    var row = new LinkedHashMap<>(owned(actor, id, false));
    row.remove("verification_hash");
    Object ciphertext = row.remove("verification_ciphertext");
    var now = mapper.currentTime(RowValues.args());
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
        mapper.findStatusLog(Map.of("id", id)));
    row.put(
        "payment",
        Optional.ofNullable(mapper.findPaymentSummary(Map.of("id", id)))
            .orElse(null));
    row.put(
        "refund",
        Optional.ofNullable(mapper.findRefundSummary(Map.of("id", id)))
            .orElse(null));
    row.put("allowedActions", allowedActions(actor, row, now));
    return row;
  }

  private List<String> allowedActions(Actor actor, Map<String, Object> row, LocalDateTime now) {
    boolean expired = (str(row, "status").equals("PENDING_PAYMENT") && OrderPolicy.paymentExpired(now, time(row, "payment_deadline")))
        || (str(row, "status").equals("PENDING_SERVICE") && OrderPolicy.noShow(now, time(row, "start_at")));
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
          && (row.containsKey("review_count") ? id(row, "review_count") == 0 : mapper.countReviews(Map.of("id", id(row, "id"))) == 0))
        actions.add("REVIEW");
    }
    return actions;
  }

  public Map<String, Object> list(
      Actor actor, String status, LocalDate from, LocalDate to, String keyword, int page, int size) {
    if (actor.merchant()) access.merchant(actor);
    else access.user(actor);
    BusinessException.require(from == null || to == null || !from.isAfter(to), "INVALID_TIME_RANGE", "开始日期不能晚于结束日期");
    BusinessException.require(status == null || Set.of("PENDING_PAYMENT", "PENDING_SERVICE", "IN_SERVICE", "COMPLETED", "CANCELLED", "CLOSED", "NO_SHOW").contains(status), "VALIDATION_ERROR", "订单状态无效");
    var result = MapperResults.page(args("u", actor.merchant() ? null : actor.id(), "status", status, "keyword", keyword == null || keyword.isBlank() ? null : "%" + keyword.trim() + "%", "from", from == null ? null : from.atStartOfDay(), "to", to == null ? null : to.plusDays(1).atStartOfDay()), page, size, mapper::findOrders, mapper::countOrders);
    var now = mapper.currentTime(RowValues.args());
    @SuppressWarnings("unchecked") var items = (List<Map<String, Object>>) result.get("items");
    var completedIds = actor.merchant() ? List.<Long>of() : items.stream()
        .filter(item -> "COMPLETED".equals(str(item, "status")))
        .map(item -> id(item, "id")).toList();
    Set<Long> reviewedIds = completedIds.isEmpty() ? Set.of()
        : new HashSet<>(mapper.findReviewedOrderIds(Map.of("ids", completedIds)));
    for (var item : items) {
      // 仅给动作计算提供批量结果，不改变列表响应字段，也不影响详情的单订单查询。
      var actionRow = new LinkedHashMap<>(item);
      actionRow.put("review_count", reviewedIds.contains(id(item, "id")) ? 1L : 0L);
      item.put("allowedActions", allowedActions(actor, actionRow, now));
    }
    result.put("serverTime", now);
    return result;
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
                      MapperResults.required(mapper.lockPet(Map.of("id", id(order, "pet_id"))));
                      var now = mapper.currentTime(RowValues.args());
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
        Optional.ofNullable(mapper.findPaymentEvent(Map.of("event", event.eventId())));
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
    now = mapper.currentTime(RowValues.args());
    if (OrderPolicy.paymentExpired(now, time(o, "payment_deadline"))) {
      settle(o, now, actor);
      return args("error", "PAYMENT_EXPIRED", "message", "支付已超时");
    }
    coupons.use(o, actor, now);
    now = mapper.currentTime(RowValues.args());
    if (OrderPolicy.paymentExpired(now, time(o, "payment_deadline"))) {
      settle(o, now, actor);
      return args("error", "PAYMENT_EXPIRED", "message", "支付已超时");
    }
    String code = tokens.generate();
    BusinessException.require(
        mapper.markPaid(args(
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
        MapperResults.insert(args(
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
                now), mapper::insertPaymentRecord);
    MapperResults.insert(args(
            "provider",
            "MOCK",
            "provider_event_id",
            event.eventId(),
            "payment_id",
            payment,
            "payload_hash",
            payload,
            "processed_at",
            now), mapper::insertPaymentEvent);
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
              if (mapper.countPaymentEvents(Map.of("id", event.eventId()))
                  > 0) return recordSuccess(o, actor, mapper.currentTime(RowValues.args()), event);
              MapperResults.required(mapper.lockEventPet(Map.of("id", id(o, "pet_id"))));
              if (settle(o, mapper.currentTime(RowValues.args()), actor)) return args("error", "PAYMENT_EXPIRED");
              BusinessException.require(
                  !Set.of("CANCELLED", "CLOSED").contains(str(o, "status")),
                  "ORDER_STATE_CONFLICT",
                  "已取消订单不可付款");
              return recordSuccess(o, actor, mapper.currentTime(RowValues.args()), event);
            });
    if (result.containsKey("error")) throw BusinessException.conflict("PAYMENT_EXPIRED", "支付超时");
    return result;
  }

  private Map<String, Object> paymentResult(long orderId) {
    return MapperResults.required(mapper.findPaymentResult(Map.of("id", orderId)));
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
      var p = MapperResults.required(mapper.findPayment(Map.of("id", id(o, "id"))));
      String refundNo = gateway.refund(id(o, "id"), money(o, "payable_amount"));
      MapperResults.insert(args(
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
              now), mapper::insertRefundRecord);
      mapper.markPaymentRefunded(Map.of("id", id(p, "id")));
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
        mapper.markCheckedIn(args("now", now, "id", id(o, "id")))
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
        mapper.markCompleted(args("now", now, "id", id(o, "id")))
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
        mapper.markTerminal(RowValues.merge(args(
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
                str(o, "status")), "timeColumn", timeColumn));
    BusinessException.require(changed == 1, "ORDER_STATE_CONFLICT", "订单已改变");
    booking.release(id(o, "id"));
    if (returnCoupon) coupons.release(o, actor, now);
    log(id(o, "id"), str(o, "status"), status, actor, reason);
  }

  public void settleOne(long id) {
    tx.run(
        () -> {
          var found =
              Optional.ofNullable(mapper.lockOrderForSettlement(Map.of("id", id)));
          if (found.isPresent()) {
            var o = found.get();
            MapperResults.required(mapper.lockSettlementPet(Map.of("id", id(o, "pet_id"))));
            settle(o, mapper.currentTime(RowValues.args()), null);
          }
          return null;
        });
  }

  private void log(long order, String from, String to, Actor actor, String reason) {
    MapperResults.insert(args(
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
            MDC.get("traceId")), mapper::insertOrderStatusLog);
  }
}
