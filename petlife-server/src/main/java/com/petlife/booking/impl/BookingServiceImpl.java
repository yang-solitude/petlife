package com.petlife.booking.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.booking.*;
import com.petlife.booking.dto.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.RowValues;
import com.petlife.mapper.BookingMapper;
import com.petlife.shop.ShopService;
import java.time.*;
import java.util.*;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class BookingServiceImpl implements BookingService {
  private final BookingMapper mapper;
  private final Transactions tx;
  private final Access access;

  public BookingServiceImpl(BookingMapper mapper, Transactions tx, Access access) {
    this.mapper = mapper;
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
    return mapper.countCoveringBusinessHours(args(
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
    var day = mapper.findDay(Map.of("date", start.toLocalDate()));
    BusinessException.require(day == null || !bool(day,"closed"), "SHOP_REST_DAY", "所选日期门店休息，请更换日期");
    BusinessException.require(
        com.petlife.shop.BusinessHoursPolicy.aligned(start.toLocalTime())
            && !start.isBefore(now.plusMinutes(60))
            && insideHours(start, end),
        "INVALID_TIME_RANGE",
        "预约需提前60分钟且在连续营业区间内");
  }

  public List<Map<String, Object>> slots(LocalDateTime start, LocalDateTime end, boolean lock) {
    return mapper.findSlots(RowValues.merge(args("start", start, "end", end), "lock", lock));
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
          mapper.increaseReservedCount(Map.of("id", id(s, "id")))
              == 1,
          "SLOT_UNAVAILABLE",
          "预约名额已满");
      mapper.insertOrderSlot(args("order", orderId, "slot", id(s, "id")));
    }
  }

  public void release(long orderId) {
    var slots =
        mapper.lockOrderSlots(Map.of("id", orderId));
    for (var slot : slots)
      if (mapper.decreaseReservedCount(Map.of("id", id(slot, "id")))
          != 1) throw new IllegalStateException("Capacity invariant failed, order=" + orderId);
  }

  public Map<String, Object> availability(Actor actor, long serviceId, long petId, LocalDate date) {
    access.user(actor);
    var now = mapper.currentTime(RowValues.args());
    window(date, now);
    var pet =
        MapperResults.required(mapper.findOwnedPet(args("id", petId, "u", actor.id())));
    var service =
        MapperResults.required(mapper.findService(Map.of("id", serviceId)));
    eligible(pet, service);
    var result =
        args("serviceVersion", id(service, "version"), "serverTime", now, "starts", List.of());
    var day = mapper.findDay(Map.of("date",date));
    if (day != null && bool(day,"closed")) {
      result.put("reason", "SHOP_REST_DAY"); result.put("message", day.get("reason")); return result;
    }
    if (!"OPEN"
        .equals(
            str(
                MapperResults.required(mapper.findShopOperation(Map.of())),
                "operation_status"))) {
      result.put("reason", "SHOP_PAUSED");
      return result;
    }
    var all = slots(date.atStartOfDay(), date.plusDays(1).atStartOfDay(), false);
    var starts = new ArrayList<>();
    int duration = (int) id(service, "duration_minutes");
    var hours =
        mapper.findBusinessHours(Map.of("day", date.getDayOfWeek().getValue()));
    if (hours.isEmpty()) { result.put("reason", "SHOP_REST_DAY"); return result; }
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
    if (starts.isEmpty()) result.put("reason", "NO_AVAILABLE_SLOT");
    return result;
  }

  public List<Map<String, Object>> merchantSlots(Actor actor, LocalDate date) {
    access.merchant(actor);
    return slots(date.atStartOfDay(), date.plusDays(1).atStartOfDay(), false);
  }

  public void configure(Actor actor, BookingSlotsRequest input) {
    tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockShop(Map.of()));
          var now = mapper.currentTime(RowValues.args());
          window(input.date(), now);
          var seen = new HashSet<LocalTime>();
          for (var item :
              input.items().stream()
                  .sorted(Comparator.comparing(BookingSlotRequest::startTime))
                  .toList()) {
            var start = input.date().atTime(item.startTime());
            var end = start.plusMinutes(30);
            BusinessException.require(
                seen.add(item.startTime())
                    && com.petlife.shop.BusinessHoursPolicy.aligned(item.startTime())
                    && start.isAfter(now)
                    && insideHours(start, end),
                "INVALID_TIME_RANGE",
                "时段重复、未对齐、已过去或超出营业时间");
            var old =
                Optional.ofNullable(mapper.lockSlotAtStart(Map.of("start", start)));
            if (old.isPresent()) {
              if (item.capacity() < id(old.get(), "reserved_count") || (!item.enabled() && id(old.get(), "reserved_count") > 0))
                throw BusinessException.conflict("CAPACITY_BELOW_RESERVED", "调整会影响已有预约，请先处理冲突订单")
                    .withDetails(args("conflicts",mapper.conflictingOrders(args("start",start,"end",end))));
              mapper.updateSlot(args(
                      "capacity",
                      item.capacity(),
                      "enabled",
                      item.enabled(),
                      "id",
                      id(old.get(), "id")));
            } else
              MapperResults.insert(args(
                      "shop_id",
                      1,
                      "start_at",
                      start,
                      "end_at",
                      end,
                      "capacity",
                      item.capacity(),
                      "enabled",
                      item.enabled()), mapper::insertBookingSlot);
          }
          return null;
        });
  }

  public Map<String,Object> day(Actor actor, LocalDate date) {
    access.merchant(actor);
    var day = mapper.findDay(Map.of("date",date));
    return day == null ? args("date",date,"closed",false,"reason","") : day;
  }

  public void configureDay(Actor actor, BookingDayRequest input) {
    tx.run(() -> {
      access.merchant(actor); MapperResults.required(mapper.lockShop(Map.of()));
      window(input.date(),mapper.currentTime(Map.of()));
      if (input.closed()) {
        var conflicts=mapper.conflictingOrders(args("start",input.date().atStartOfDay(),"end",input.date().plusDays(1).atStartOfDay()));
        if (!conflicts.isEmpty()) throw BusinessException.conflict("ACTIVE_BOOKING_ON_REST_DAY","当天已有预约，请先处理冲突订单").withDetails(args("conflicts",conflicts));
      }
      mapper.saveDay(args("date",input.date(),"closed",input.closed(),"reason",input.reason()));
      return null;
    });
  }
}
