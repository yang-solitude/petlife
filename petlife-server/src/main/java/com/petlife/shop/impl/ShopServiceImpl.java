package com.petlife.shop.impl;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.storage.AssetService;
import com.petlife.mapper.ShopMapper;
import com.petlife.shop.*;
import com.petlife.shop.dto.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ShopServiceImpl implements ShopService {
  private final ShopMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final PublicCache cache;
  private final AssetService assets;
  private final Audit audit;

  public ShopServiceImpl(
      ShopMapper mapper,
      Transactions tx,
      Access access,
      PublicCache cache,
      AssetService assets,
      Audit audit) {
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.cache = cache;
    this.assets = assets;
    this.audit = audit;
  }

  private void lock(Actor actor, int version) {
    access.merchant(actor);
    var shop = MapperResults.required(mapper.lockShop(Map.of()));
    BusinessException.require(id(shop, "version") == version, "VERSION_CONFLICT", "店铺已被修改");
  }

  public void save(Actor actor, ShopInputRequest p) {
    tx.run(
        () -> {
          lock(actor, p.expectedVersion());
          assets.bind(actor, p.coverAssetId(), "SHOP", true);
          mapper.updateShop(args(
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

  public void operation(Actor actor, ShopOperationRequest p) {
    tx.run(
        () -> {
          lock(actor, p.expectedVersion());
          mapper.updateOperationStatus(args("state", p.status(), "version", p.expectedVersion()));
          changed(actor, p.status());
          return null;
        });
  }

  public void hours(Actor actor, ShopHoursRequest p) {
    tx.run(
        () -> {
          lock(actor, p.expectedVersion());
          var sorted =
              p.items().stream()
                  .sorted(
                      Comparator.comparing(ShopHourRequest::weekday)
                          .thenComparing(ShopHourRequest::startTime))
                  .toList();
          ShopHourRequest previous = null;
          for (var hour : sorted) {
            BusinessException.require(
                com.petlife.shop.BusinessHoursPolicy.aligned(hour.startTime())
                    && com.petlife.shop.BusinessHoursPolicy.aligned(hour.endTime())
                    && hour.startTime().isBefore(hour.endTime()),
                "INVALID_TIME_RANGE",
                "营业区间需对齐半小时且开始早于结束");
            if (previous != null && previous.weekday().equals(hour.weekday()))
              BusinessException.require(
                  !hour.startTime().isBefore(previous.endTime()), "INVALID_TIME_RANGE", "营业区间不能重叠");
            previous = hour;
          }
          var conflicts = new ArrayList<Map<String,Object>>();
          for (var order : mapper.findActiveAppointments(Map.of())) {
            var start = time(order, "start_at");
            var end = time(order, "end_at");
            boolean covered = sorted.stream()
                    .anyMatch(
                        h ->
                            h.weekday() == start.getDayOfWeek().getValue()
                                && !start.toLocalTime().isBefore(h.startTime())
                                && !end.toLocalTime().isAfter(h.endTime()));
            if (!covered) conflicts.add(order);
          }
          if (!conflicts.isEmpty()) throw BusinessException.conflict("ACTIVE_BOOKING_OUTSIDE_HOURS", "营业时间会影响已有预约").withDetails(args("conflicts",conflicts));
          mapper.deleteBusinessHours(Map.of());
          for (var h : sorted)
            MapperResults.insert(args(
                    "shop_id",
                    1,
                    "weekday",
                    h.weekday(),
                    "start_time",
                    h.startTime(),
                    "end_time",
                    h.endTime()), mapper::insertShopBusinessHour);
          mapper.incrementVersion(Map.of());
          changed(actor, "营业时间修改");
          return null;
        });
  }

  

  private void changed(Actor a, String reason) {
    cache.invalidate(PublicCache.SHOP);
    audit.log(a, "SHOP_UPDATE", "shop", 1, reason);
  }
}
