package com.petlife.infrastructure;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.coupon.CouponService;
import com.petlife.infrastructure.storage.AssetService;
import com.petlife.mapper.MaintenanceJobsMapper;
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
  private final MaintenanceJobsMapper mapper;
  private final OrderService orders;
  private final CouponService coupons;
  private final PublicCache cache;
  private final AssetService assets;

  public MaintenanceJobs(
      MaintenanceJobsMapper mapper,
      OrderService orders,
      CouponService coupons,
      PublicCache cache,
      AssetService assets) {
    this.mapper = mapper;
    this.orders = orders;
    this.coupons = coupons;
    this.cache = cache;
    this.assets = assets;
  }

  @Scheduled(fixedDelay = 60000, initialDelay = 60000)
  public void expireOrders() {
    for (var row :
        mapper.findExpiredOrders(Map.of()))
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
        mapper.countCapacityMismatches(Map.of());
    long payment =
        mapper.countPaymentMismatches(Map.of());
    long coupon =
        mapper.countCouponMismatches(Map.of());
    if (capacity + payment + coupon > 0)
      log.error(
          "Reconciliation mismatch: capacity={}, payment={}, coupon={}", capacity, payment, coupon);
    else log.info("Reconciliation passed");
    assets.cleanup();
  }
}
