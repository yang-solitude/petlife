package com.petlife.catalog;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.storage.AssetService;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CatalogService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final PublicCache cache;
  private final AssetService assets;
  private final Audit audit;

  public CatalogService(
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

  public Map<String, Object> shop(boolean merchant) {
    Map<String, Object> result =
        new LinkedHashMap<>(
            merchant
                ? db.one("SELECT * FROM shop WHERE id=1", Map.of())
                : cache.get(
                    PublicCache.SHOP,
                    Map.class,
                    () ->
                        db.one(
                            "SELECT"
                                + " id,name,address,contact_phone,description,cover_asset_id,operation_status,version"
                                + " FROM shop WHERE id=1",
                            Map.of())));
    result.put(
        "operation_status",
        db.one("SELECT operation_status FROM shop WHERE id=1", Map.of()).get("operation_status"));
    result.put(
        "businessHours",
        db.list(
            "SELECT weekday,start_time,end_time FROM shop_business_hour WHERE shop_id=1 ORDER BY"
                + " weekday,start_time",
            Map.of()));
    result.put(
        "rating",
        db.one(
            "SELECT COUNT(*) AS review_count,AVG(rating) AS average_rating FROM review WHERE"
                + " shop_id=1 AND visibility='VISIBLE'",
            Map.of()));
    return result;
  }

  public Object categories(boolean merchant) {
    return merchant
        ? db.list("SELECT * FROM service_category ORDER BY sort_order,id", Map.of())
        : cache.get(
            PublicCache.CATEGORIES,
            List.class,
            () ->
                db.list(
                    "SELECT id,name,sort_order FROM service_category WHERE enabled=1 ORDER BY"
                        + " sort_order,id",
                    Map.of()));
  }

  public Map<String, Object> category(Actor actor, Long id, CatalogController.Category r) {
    return tx.run(
        () -> {
          access.merchant(actor);
          db.one("SELECT id FROM shop WHERE id=1 FOR UPDATE", Map.of());
          var values = args("name", r.name(), "sort_order", r.sortOrder(), "enabled", r.enabled());
          long resource;
          if (id == null) resource = db.insert("service_category", values);
          else {
            resource = id;
            db.one("SELECT id FROM service_category WHERE id=:id FOR UPDATE", Map.of("id", id));
            values.put("id", id);
            db.update(
                "UPDATE service_category SET name=:name,sort_order=:sort_order,enabled=:enabled"
                    + " WHERE id=:id",
                values);
          }
          cache.invalidate(PublicCache.CATEGORIES);
          audit.log(actor, "CATEGORY_SAVE", "category", resource, r.name());
          return args("categoryId", resource);
        });
  }

  public Map<String, Object> save(Actor actor, Long id, CatalogController.ServiceInput r) {
    return tx.run(
        () -> {
          access.merchant(actor);
          db.one("SELECT id FROM shop WHERE id=1 FOR UPDATE", Map.of());
          BusinessException.require(
              r.durationMinutes() % 30 == 0 && r.maxWeightKg().compareTo(r.minWeightKg()) >= 0,
              "VALIDATION_ERROR",
              "时长或体重范围错误");
          db.one(
              "SELECT id FROM service_category WHERE id=:id AND enabled=1",
              Map.of("id", r.categoryId()));
          assets.bind(actor, r.coverAssetId(), "SERVICE", true);
          var p =
              args(
                  "category_id",
                  r.categoryId(),
                  "name",
                  r.name(),
                  "description",
                  Objects.toString(r.description(), ""),
                  "price",
                  r.price(),
                  "duration_minutes",
                  r.durationMinutes(),
                  "pet_species",
                  r.petSpecies(),
                  "min_weight_kg",
                  r.minWeightKg(),
                  "max_weight_kg",
                  r.maxWeightKg(),
                  "cover_asset_id",
                  r.coverAssetId());
          long resource;
          if (id == null) resource = db.insert("service_item", p);
          else {
            var current =
                db.one(
                    "SELECT * FROM service_item WHERE id=:id AND shop_id=1 FOR UPDATE",
                    Map.of("id", id));
            BusinessException.require(
                r.expectedVersion() != null && id(current, "version") == r.expectedVersion(),
                "VERSION_CONFLICT",
                "服务已被修改");
            resource = id;
            p.put("id", id);
            p.put("version", r.expectedVersion());
            db.update(
                "UPDATE service_item SET"
                    + " category_id=:category_id,name=:name,description=:description,price=:price,duration_minutes=:duration_minutes,pet_species=:pet_species,min_weight_kg=:min_weight_kg,max_weight_kg=:max_weight_kg,cover_asset_id=:cover_asset_id,version=version+1"
                    + " WHERE id=:id AND shop_id=1 AND version=:version",
                p);
          }
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "SERVICE_SAVE", "service", resource, r.name());
          return db.one(
              "SELECT * FROM service_item WHERE id=:id AND shop_id=1", Map.of("id", resource));
        });
  }

  public void status(Actor actor, long id, CatalogController.ServiceStatus r) {
    tx.run(
        () -> {
          access.merchant(actor);
          db.one("SELECT id FROM shop WHERE id=1 FOR UPDATE", Map.of());
          var service =
              db.one(
                  "SELECT * FROM service_item WHERE id=:id AND shop_id=1 FOR UPDATE",
                  Map.of("id", id));
          BusinessException.require(
              id(service, "version") == r.expectedVersion(), "VERSION_CONFLICT", "服务已被修改");
          if (r.status().equals("ON_SALE"))
            db.one(
                "SELECT id FROM service_category WHERE id=:id AND enabled=1",
                Map.of("id", id(service, "category_id")));
          db.update(
              "UPDATE service_item SET status=:status,version=version+1 WHERE id=:id AND shop_id=1"
                  + " AND version=:version",
              args("status", r.status(), "version", r.expectedVersion(), "id", id));
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "SERVICE_STATUS", "service", id, r.status());
          return null;
        });
  }

  public Object services(
      boolean merchant,
      Long categoryId,
      String keyword,
      BigDecimal min,
      BigDecimal max,
      String species,
      BigDecimal weight,
      int page,
      int size) {
    if (page < 1 || size < 1 || size > 100)
      throw new BusinessException(400, "VALIDATION_ERROR", "分页参数错误");
    if (!merchant) {
      // A single bounded catalog cache; filtering/pagination still obeys API limits.
      List<Map<String, Object>> list =
          cache.get(
              PublicCache.SERVICES,
              List.class,
              () ->
                  db.list(
                      "SELECT"
                          + " s.id,s.category_id,s.name,s.description,s.price,s.duration_minutes,s.pet_species,s.min_weight_kg,s.max_weight_kg,s.version,s.cover_asset_id,c.name"
                          + " AS category_name FROM service_item s JOIN service_category c ON"
                          + " c.id=s.category_id WHERE s.shop_id=1 AND s.status='ON_SALE' ORDER BY"
                          + " s.id DESC",
                      Map.of()));
      var matches =
          list.stream()
              .filter(
                  r ->
                      categoryId == null
                          || Objects.toString(r.get("category_id")).equals(categoryId.toString()))
              .filter(r -> keyword == null || str(r, "name").contains(keyword))
              .filter(
                  r -> min == null || new BigDecimal(r.get("price").toString()).compareTo(min) >= 0)
              .filter(
                  r -> max == null || new BigDecimal(r.get("price").toString()).compareTo(max) <= 0)
              .filter(r -> species == null || species.equals(str(r, "pet_species")))
              .filter(
                  r ->
                      weight == null
                          || (new BigDecimal(r.get("min_weight_kg").toString()).compareTo(weight)
                                  <= 0
                              && new BigDecimal(r.get("max_weight_kg").toString()).compareTo(weight)
                                  >= 0))
              .toList();
      return args(
          "items",
          matches.stream().skip(((long) page - 1) * size).limit(size).toList(),
          "total",
          matches.size(),
          "page",
          page,
          "size",
          size);
    }
    var p = args();
    String where = " FROM service_item WHERE shop_id=1";
    if (categoryId != null) {
      where += " AND category_id=:category";
      p.put("category", categoryId);
    }
    if (keyword != null) {
      where += " AND name LIKE :keyword";
      p.put("keyword", "%" + keyword + "%");
    }
    return db.page(
        "SELECT *" + where + " ORDER BY id DESC", "SELECT COUNT(*)" + where, p, page, size);
  }
}
