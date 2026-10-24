package com.petlife.statistics.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.common.*;
import com.petlife.identity.Access;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.RowValues;
import com.petlife.mapper.StatisticsMapper;
import com.petlife.order.OrderPolicy;
import com.petlife.statistics.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class StatisticsServiceImpl implements StatisticsService {
  private final StatisticsMapper mapper;
  private final Access access;

  public StatisticsServiceImpl(StatisticsMapper mapper, Access access) {
    this.mapper = mapper;
    this.access = access;
  }

  public Map<String, Object> overview(OffsetDateTime from, OffsetDateTime to) {
    access.merchant(access.current());
    var start = from == null ? mapper.currentTime(RowValues.args()).toLocalDate().atStartOfDay() : OrderPolicy.shanghai(from);
    var end = to == null ? start.plusDays(1) : OrderPolicy.shanghai(to);
    BusinessException.require(
        start.isBefore(end) && Duration.between(start, end).compareTo(Duration.ofDays(90)) <= 0,
        "INVALID_TIME_RANGE",
        "统计窗口必须为正且不超过90天");
    var p = args("from", start, "to", end);
    var paid =
        MapperResults.required(mapper.summarizePayments(p));
    var refund =
        MapperResults.required(mapper.summarizeRefunds(p));
    var result =
        args(
            "from",
            start,
            "to",
            end,
            "createdOrders",
            mapper.countCreatedOrders(p),
            "payments",
            paid,
            "refunds",
            refund,
            "netReceipts",
            money(paid, "amount").subtract(money(refund, "amount")),
            "completedOrders",
            mapper.countCompletedOrders(p),
            "noShows",
            mapper.countNoShows(p),
            "appointments",
            mapper.groupAppointments(p),
            "reviews",
            MapperResults.required(mapper.summarizeReviews(p)));
    result.put("cancelledOrders",mapper.countCancelledOrders(p));
    result.put("services",mapper.groupServices(p));
    result.put("categories",mapper.groupCategories(p));
    addAppointmentTotals(result);
    return result;
  }

  public Map<String, Object> customerOverview(com.petlife.identity.Actor actor, OffsetDateTime from, OffsetDateTime to) {
    access.user(actor);
    var start = from == null ? mapper.currentTime(RowValues.args()).toLocalDate().atStartOfDay() : OrderPolicy.shanghai(from);
    var end = to == null ? start.plusDays(1) : OrderPolicy.shanghai(to);
    BusinessException.require(start.isBefore(end) && Duration.between(start, end).compareTo(Duration.ofDays(90)) <= 0,
        "INVALID_TIME_RANGE", "统计窗口必须为正且不超过90天");
    var p = args("from", start, "to", end, "user", actor.id());
    var paid = MapperResults.required(mapper.summarizeUserPayments(p));
    var refund = MapperResults.required(mapper.summarizeUserRefunds(p));
    var result = args("from", start, "to", end, "createdOrders", mapper.countUserCreatedOrders(p),
        "payments", paid, "refunds", refund, "netReceipts", money(paid, "amount").subtract(money(refund, "amount")),
        "completedOrders", mapper.countUserCompletedOrders(p), "cancelledOrders", mapper.countUserCancelledOrders(p),
        "appointments", mapper.groupUserAppointments(p));
    addAppointmentTotals(result);
    return result;
  }

  private void addAppointmentTotals(Map<String,Object> result) {
    @SuppressWarnings("unchecked") var rows = (List<Map<String,Object>>) result.get("appointments");
    result.put("appointmentCount", rows.stream().mapToLong(r -> id(r,"count")).sum());
    result.put("pendingAppointments", rows.stream().filter(r -> Set.of("PENDING_SERVICE","IN_SERVICE").contains(str(r,"status"))).mapToLong(r -> id(r,"count")).sum());
    result.put("serverTime", mapper.currentTime(Map.of()));
  }
}
