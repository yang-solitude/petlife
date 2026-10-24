package com.petlife.infrastructure;

import static com.petlife.infrastructure.Database.*;

import com.petlife.coupon.CouponService;
import com.petlife.infrastructure.storage.AssetService;
import com.petlife.order.OrderService;
import java.util.*;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "petlife.jobs-enabled", havingValue = "true", matchIfMissing = true)
public class MaintenanceJobs {
  private static final Logger log = LoggerFactory.getLogger(MaintenanceJobs.class);
  private final Database db;
  private final OrderService orders;
  private final CouponService coupons;
  private final PublicCache cache;
  private final AssetService assets;

  public MaintenanceJobs(
      Database db,
      OrderService orders,
      CouponService coupons,
      PublicCache cache,
      AssetService assets) {
    this.db = db;
    this.orders = orders;
    this.coupons = coupons;
    this.cache = cache;
    this.assets = assets;
  }

  @Scheduled(fixedDelay = 60000, initialDelay = 60000)
  public void expireOrders() {
    for (var row :
        db.list(
            "SELECT id FROM service_order WHERE (status='PENDING_PAYMENT' AND"
                + " payment_deadline<=CURRENT_TIMESTAMP(3)) OR (status='PENDING_SERVICE' AND"
                + " start_at<CURRENT_TIMESTAMP(3)-INTERVAL 15 MINUTE) ORDER BY id LIMIT 100",
            Map.of()))
      try {
        orders.settleOne(id(row, "id"));
      } catch (RuntimeException ex) {
        log.error("Order expiry failed, order={}", row.get("id"), ex);
      }
    coupons.expire();
    cache.retry();
  }

  @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Shanghai")
  public void reconcile() {
    long capacity =
        db.count(
            "SELECT COUNT(*) FROM booking_slot s WHERE s.reserved_count<>(SELECT COUNT(*) FROM"
                + " order_slot os JOIN service_order o ON o.id=os.order_id WHERE os.slot_id=s.id"
                + " AND o.capacity_state='HELD')",
            Map.of());
    long payment =
        db.count(
            "SELECT COUNT(*) FROM service_order o LEFT JOIN payment_record p ON p.order_id=o.id"
                + " LEFT JOIN refund_record r ON r.order_id=o.id WHERE (o.payment_status='PAID' AND"
                + " (p.id IS NULL OR p.status<>'SUCCESS')) OR (o.payment_status='REFUNDED' AND"
                + " (p.status<>'REFUNDED' OR r.id IS NULL)) OR (o.payment_status='UNPAID' AND p.id"
                + " IS NOT NULL)",
            Map.of());
    long coupon =
        db.count(
            "SELECT COUNT(*) FROM user_coupon u LEFT JOIN service_order o ON o.id=u.locked_order_id"
                + " WHERE (u.status='LOCKED' AND (o.id IS NULL OR o.status<>'PENDING_PAYMENT' OR"
                + " o.user_coupon_id<>u.id)) OR (u.status='USED' AND (o.id IS NULL OR"
                + " o.payment_status<>'PAID' OR o.user_coupon_id<>u.id))",
            Map.of());
    if (capacity + payment + coupon > 0)
      log.error(
          "Reconciliation mismatch: capacity={}, payment={}, coupon={}", capacity, payment, coupon);
    else log.info("Reconciliation passed");
    assets.cleanup();
  }
}
