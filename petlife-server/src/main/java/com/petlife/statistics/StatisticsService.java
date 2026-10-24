package com.petlife.statistics;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.*;
import com.petlife.identity.Access;
import com.petlife.infrastructure.Database;
import com.petlife.order.OrderPolicy;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class StatisticsService {
  private final Database db;
  private final Access access;

  public StatisticsService(Database db, Access access) {
    this.db = db;
    this.access = access;
  }

  public Map<String, Object> overview(OffsetDateTime from, OffsetDateTime to) {
    access.merchant(access.current());
    var start = from == null ? db.now().toLocalDate().atStartOfDay() : OrderPolicy.shanghai(from);
    var end = to == null ? start.plusDays(1) : OrderPolicy.shanghai(to);
    BusinessException.require(
        start.isBefore(end) && Duration.between(start, end).compareTo(Duration.ofDays(90)) <= 0,
        "INVALID_TIME_RANGE",
        "统计窗口必须为正且不超过90天");
    var p = args("from", start, "to", end);
    var paid =
        db.one(
            "SELECT COUNT(*) AS count,COALESCE(SUM(amount),0) AS amount FROM payment_record WHERE"
                + " paid_at>=:from AND paid_at<:to",
            p);
    var refund =
        db.one(
            "SELECT COUNT(*) AS count,COALESCE(SUM(amount),0) AS amount FROM refund_record WHERE"
                + " refunded_at>=:from AND refunded_at<:to",
            p);
    var result =
        args(
            "from",
            start,
            "to",
            end,
            "createdOrders",
            db.count(
                "SELECT COUNT(*) FROM service_order WHERE shop_id=1 AND created_at>=:from AND"
                    + " created_at<:to",
                p),
            "payments",
            paid,
            "refunds",
            refund,
            "netReceipts",
            money(paid, "amount").subtract(money(refund, "amount")),
            "completedOrders",
            db.count(
                "SELECT COUNT(*) FROM service_order WHERE shop_id=1 AND completed_at>=:from AND"
                    + " completed_at<:to",
                p),
            "noShows",
            db.count(
                "SELECT COUNT(*) FROM service_order WHERE shop_id=1 AND no_show_at>=:from AND"
                    + " no_show_at<:to",
                p),
            "appointments",
            db.list(
                "SELECT DATE(start_at) AS date,status,COUNT(*) AS count FROM service_order WHERE"
                    + " shop_id=1 AND start_at>=:from AND start_at<:to GROUP BY"
                    + " DATE(start_at),status ORDER BY date,status",
                p),
            "reviews",
            db.one(
                "SELECT COUNT(*) AS count,AVG(rating) AS average_rating FROM review WHERE shop_id=1"
                    + " AND visibility='VISIBLE' AND created_at>=:from AND created_at<:to",
                p));
    return result;
  }
}
