package com.petlife.booking;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.shop.ShopService;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class BookingService {
  private final Database db;
  private final Transactions tx;
  private final Access access;

  public BookingService(Database db, Transactions tx, Access access) {
    this.db = db;
    this.tx = tx;
    this.access = access;
  }

  public void window(LocalDate date, LocalDateTime now) {
    BusinessException.require(
        !date.isBefore(now.toLocalDate()) && date.isBefore(now.toLocalDate().plusDays(14)),
        "INVALID_TIME_RANGE",
        "仅可预约未来14个自然日");
  }

  public boolean insideHours(LocalDateTime start, LocalDateTime end) {
    if (!start.toLocalDate().equals(end.toLocalDate())) return false;
    return db.count(
            "SELECT COUNT(*) FROM shop_business_hour WHERE shop_id=1 AND weekday=:day AND"
                + " start_time<=:start AND end_time>=:end",
            args(
                "day",
                start.getDayOfWeek().getValue(),
                "start",
                start.toLocalTime(),
                "end",
                end.toLocalTime()))
        > 0;
  }

  public void eligible(Map<String, Object> pet, Map<String, Object> service) {
    BusinessException.require(
        "ON_SALE".equals(str(service, "status"))
            && str(pet, "species").equals(str(service, "pet_species"))
            && money(pet, "weight_kg").compareTo(money(service, "min_weight_kg")) >= 0
            && money(pet, "weight_kg").compareTo(money(service, "max_weight_kg")) <= 0,
        "SERVICE_NOT_APPLICABLE",
        "服务未上架或不适用于该宠物");
  }

  public void validateTime(LocalDateTime start, LocalDateTime end, LocalDateTime now) {
    window(start.toLocalDate(), now);
    BusinessException.require(
        ShopService.aligned(start.toLocalTime())
            && !start.isBefore(now.plusMinutes(60))
            && insideHours(start, end),
        "INVALID_TIME_RANGE",
        "预约需提前60分钟且在连续营业区间内");
  }

  public List<Map<String, Object>> slots(LocalDateTime start, LocalDateTime end, boolean lock) {
    return db.list(
        "SELECT * FROM booking_slot WHERE shop_id=1 AND start_at>=:start AND start_at<:end ORDER BY"
            + " start_at"
            + (lock ? " FOR UPDATE" : ""),
        args("start", start, "end", end));
  }

  public boolean available(List<Map<String, Object>> slots, LocalDateTime start, int minutes) {
    if (slots.size() != minutes / 30) return false;
    for (int i = 0; i < slots.size(); i++) {
      var s = slots.get(i);
      if (!start.plusMinutes(i * 30L).equals(time(s, "start_at"))
          || !bool(s, "enabled")
          || id(s, "reserved_count") >= id(s, "capacity")) return false;
    }
    return true;
  }

  public void occupy(long orderId, List<Map<String, Object>> slots) {
    for (var s : slots) {
      BusinessException.require(
          db.update(
                  "UPDATE booking_slot SET reserved_count=reserved_count+1 WHERE id=:id AND"
                      + " shop_id=1 AND enabled=1 AND reserved_count<capacity",
                  Map.of("id", id(s, "id")))
              == 1,
          "SLOT_UNAVAILABLE",
          "预约名额已满");
      db.update(
          "INSERT INTO order_slot(order_id,slot_id,shop_id) VALUES(:order,:slot,1)",
          args("order", orderId, "slot", id(s, "id")));
    }
  }

  public void release(long orderId) {
    var slots =
        db.list(
            "SELECT s.id FROM booking_slot s JOIN order_slot os ON os.slot_id=s.id WHERE"
                + " os.order_id=:id ORDER BY s.start_at FOR UPDATE",
            Map.of("id", orderId));
    for (var slot : slots)
      if (db.update(
              "UPDATE booking_slot SET reserved_count=reserved_count-1 WHERE id=:id AND"
                  + " reserved_count>0",
              Map.of("id", id(slot, "id")))
          != 1) throw new IllegalStateException("Capacity invariant failed, order=" + orderId);
  }

  public Map<String, Object> availability(Actor actor, long serviceId, long petId, LocalDate date) {
    var now = db.now();
    window(date, now);
    var pet =
        db.one(
            "SELECT * FROM pet_profile WHERE id=:id AND user_id=:u AND deleted_at IS NULL",
            args("id", petId, "u", actor.id()));
    var service =
        db.one("SELECT * FROM service_item WHERE id=:id AND shop_id=1", Map.of("id", serviceId));
    eligible(pet, service);
    var result =
        args("serviceVersion", id(service, "version"), "serverTime", now, "starts", List.of());
    if (!"OPEN"
        .equals(
            str(
                db.one("SELECT operation_status FROM shop WHERE id=1", Map.of()),
                "operation_status"))) {
      result.put("reason", "SHOP_PAUSED");
      return result;
    }
    var all = slots(date.atStartOfDay(), date.plusDays(1).atStartOfDay(), false);
    var starts = new ArrayList<>();
    int duration = (int) id(service, "duration_minutes");
    var hours =
        db.list(
            "SELECT start_time,end_time FROM shop_business_hour WHERE shop_id=1 AND weekday=:day"
                + " ORDER BY start_time",
            Map.of("day", date.getDayOfWeek().getValue()));
    for (var slot : all) {
      var start = time(slot, "start_at");
      var end = start.plusMinutes(duration);
      boolean inHours =
          start.toLocalDate().equals(end.toLocalDate())
              && hours.stream()
                  .anyMatch(
                      h ->
                          !start
                                  .toLocalTime()
                                  .isBefore(((java.sql.Time) h.get("start_time")).toLocalTime())
                              && !end.toLocalTime()
                                  .isAfter(((java.sql.Time) h.get("end_time")).toLocalTime()));
      if (start.isBefore(now.plusMinutes(60)) || !inHours) continue;
      var covering =
          all.stream()
              .filter(
                  s -> !time(s, "start_at").isBefore(start) && time(s, "start_at").isBefore(end))
              .toList();
      if (available(covering, start, duration))
        starts.add(
            args(
                "startAt",
                start,
                "endAt",
                end,
                "minRemaining",
                covering.stream()
                    .mapToLong(s -> id(s, "capacity") - id(s, "reserved_count"))
                    .min()
                    .orElse(0)));
    }
    result.put("starts", starts);
    return result;
  }

  public void configure(Actor actor, BookingController.Slots input) {
    tx.run(
        () -> {
          access.merchant(actor);
          db.one("SELECT id FROM shop WHERE id=1 FOR UPDATE", Map.of());
          var now = db.now();
          window(input.date(), now);
          var seen = new HashSet<LocalTime>();
          for (var item :
              input.items().stream()
                  .sorted(Comparator.comparing(BookingController.Slot::startTime))
                  .toList()) {
            var start = input.date().atTime(item.startTime());
            var end = start.plusMinutes(30);
            BusinessException.require(
                seen.add(item.startTime())
                    && ShopService.aligned(item.startTime())
                    && start.isAfter(now)
                    && insideHours(start, end),
                "INVALID_TIME_RANGE",
                "时段重复、未对齐、已过去或超出营业时间");
            var old =
                db.optional(
                    "SELECT * FROM booking_slot WHERE shop_id=1 AND start_at=:start FOR UPDATE",
                    Map.of("start", start));
            if (old.isPresent()) {
              BusinessException.require(
                  item.capacity() >= id(old.get(), "reserved_count"),
                  "CAPACITY_BELOW_RESERVED",
                  "容量不能低于已占用数");
              db.update(
                  "UPDATE booking_slot SET capacity=:capacity,enabled=:enabled WHERE id=:id",
                  args(
                      "capacity",
                      item.capacity(),
                      "enabled",
                      item.enabled(),
                      "id",
                      id(old.get(), "id")));
            } else
              db.insert(
                  "booking_slot",
                  args(
                      "shop_id",
                      1,
                      "start_at",
                      start,
                      "end_at",
                      end,
                      "capacity",
                      item.capacity(),
                      "enabled",
                      item.enabled()));
          }
          return null;
        });
  }
}
