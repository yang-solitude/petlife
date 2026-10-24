package com.petlife.shop;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.storage.AssetService;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ShopService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final PublicCache cache;
  private final AssetService assets;
  private final Audit audit;

  public ShopService(
      Database db,
      Transactions tx,
      Access access,
      PublicCache cache,
      AssetService assets,
      Audit audit) {
    this.db = db;
    this.tx = tx;
    this.access = access;
    this.cache = cache;
    this.assets = assets;
    this.audit = audit;
  }

  private void lock(Actor actor, int version) {
    access.merchant(actor);
    var shop = db.one("SELECT * FROM shop WHERE id=1 FOR UPDATE", Map.of());
    BusinessException.require(id(shop, "version") == version, "VERSION_CONFLICT", "店铺已被修改");
  }

  public void save(Actor actor, ShopController.ShopInput p) {
    tx.run(
        () -> {
          lock(actor, p.expectedVersion());
          assets.bind(actor, p.coverAssetId(), "SHOP", true);
          db.update(
              "UPDATE shop SET"
                  + " name=:name,address=:address,contact_phone=:phone,description=:description,cover_asset_id=:cover,version=version+1"
                  + " WHERE id=1 AND version=:version",
              args(
                  "name",
                  p.name(),
                  "address",
                  p.address(),
                  "phone",
                  p.contactPhone(),
                  "description",
                  Objects.toString(p.description(), ""),
                  "cover",
                  p.coverAssetId(),
                  "version",
                  p.expectedVersion()));
          changed(actor, "资料修改");
          return null;
        });
  }

  public void operation(Actor actor, ShopController.Operation p) {
    tx.run(
        () -> {
          lock(actor, p.expectedVersion());
          db.update(
              "UPDATE shop SET operation_status=:state,version=version+1 WHERE id=1 AND"
                  + " version=:version",
              args("state", p.status(), "version", p.expectedVersion()));
          changed(actor, p.status());
          return null;
        });
  }

  public void hours(Actor actor, ShopController.Hours p) {
    tx.run(
        () -> {
          lock(actor, p.expectedVersion());
          var sorted =
              p.items().stream()
                  .sorted(
                      Comparator.comparing(ShopController.Hour::weekday)
                          .thenComparing(ShopController.Hour::startTime))
                  .toList();
          ShopController.Hour previous = null;
          for (var hour : sorted) {
            BusinessException.require(
                aligned(hour.startTime())
                    && aligned(hour.endTime())
                    && hour.startTime().isBefore(hour.endTime()),
                "INVALID_TIME_RANGE",
                "营业区间需对齐半小时且开始早于结束");
            if (previous != null && previous.weekday().equals(hour.weekday()))
              BusinessException.require(
                  !hour.startTime().isBefore(previous.endTime()), "INVALID_TIME_RANGE", "营业区间不能重叠");
            previous = hour;
          }
          for (var order :
              db.list(
                  "SELECT start_at,end_at FROM service_order WHERE shop_id=1 AND status IN"
                      + " ('PENDING_PAYMENT','PENDING_SERVICE','IN_SERVICE')",
                  Map.of())) {
            var start = time(order, "start_at");
            var end = time(order, "end_at");
            BusinessException.require(
                sorted.stream()
                    .anyMatch(
                        h ->
                            h.weekday() == start.getDayOfWeek().getValue()
                                && !start.toLocalTime().isBefore(h.startTime())
                                && !end.toLocalTime().isAfter(h.endTime())),
                "ACTIVE_BOOKING_OUTSIDE_HOURS",
                "营业时间会影响已有预约");
          }
          db.update("DELETE FROM shop_business_hour WHERE shop_id=1", Map.of());
          for (var h : sorted)
            db.insert(
                "shop_business_hour",
                args(
                    "shop_id",
                    1,
                    "weekday",
                    h.weekday(),
                    "start_time",
                    h.startTime(),
                    "end_time",
                    h.endTime()));
          db.update("UPDATE shop SET version=version+1 WHERE id=1", Map.of());
          changed(actor, "营业时间修改");
          return null;
        });
  }

  public static boolean aligned(LocalTime t) {
    return t.getMinute() % 30 == 0 && t.getSecond() == 0 && t.getNano() == 0;
  }

  private void changed(Actor a, String reason) {
    cache.invalidate(PublicCache.SHOP);
    audit.log(a, "SHOP_UPDATE", "shop", 1, reason);
  }
}
