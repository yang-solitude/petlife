package com.petlife.catalog.impl;

import static com.petlife.infrastructure.RowValues.*;

import com.petlife.catalog.*;
import com.petlife.catalog.dto.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.storage.AssetService;
import com.petlife.mapper.CatalogMapper;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CatalogServiceImpl implements CatalogService {
  private final CatalogMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final PublicCache cache;
  private final AssetService assets;
  private final Audit audit;

  public CatalogServiceImpl(
      CatalogMapper mapper,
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

  public Map<String, Object> merchantShop(Actor actor) {
    access.merchant(actor);
    return shop(true);
  }

  public Object merchantCategories(Actor actor) {
    access.merchant(actor);
    return categories(true);
  }

  public Object merchantServices(Actor actor, Long categoryId, String keyword, int page, int size) {
    access.merchant(actor);
    return services(true, categoryId, keyword, null, null, null, null, page, size);
  }

  public Map<String, Object> detail(Actor actor, long id) {
    access.merchant(actor);
    return MapperResults.required(mapper.findService(Map.of("id", id)));
  }

  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> publicCatalog() {
    return cache.get(PublicCache.SERVICES, List.class, () -> mapper.findPublicServices(Map.of()));
  }

  public Map<String, Object> publicDetail(long id) {
    if (id <= 0) throw new BusinessException(400, "VALIDATION_ERROR", "服务编号必须为正整数");
    // Reuse the catalog key: save/status/category/delete all invalidate this same cache.
    return publicCatalog().stream()
        .filter(r -> Objects.toString(r.get("id")).equals(Long.toString(id)))
        .findFirst()
        .map(LinkedHashMap::new)
        .orElseThrow(BusinessException::missing);
  }

  public Map<String, Object> shop(boolean merchant) {
    Map<String, Object> result =
        new LinkedHashMap<>(
            merchant
                ? MapperResults.required(mapper.findShop(Map.of()))
                : cache.get(PublicCache.SHOP, Map.class, () -> publicShopSnapshot()));
    result.put(
        "operation_status",
        MapperResults.required(mapper.findShopOperation(Map.of())).get("operation_status"));
    if (merchant) result.put("businessHours", mapper.findBusinessHours(Map.of()));
    result.put(
        "rating",
        merchant
            ? MapperResults.required(mapper.summarizeReviews(Map.of()))
            : cache.reviews(
                "summary",
                Map.class,
                () -> MapperResults.required(mapper.summarizeReviews(Map.of()))));
    return result;
  }

  private Map<String, Object> publicShopSnapshot() {
    var shop = new LinkedHashMap<>(MapperResults.required(mapper.findPublicShop(Map.of())));
    shop.put("businessHours", mapper.findBusinessHours(Map.of()));
    return shop;
  }

  public Object categories(boolean merchant) {
    return merchant
        ? mapper.findCategories(Map.of())
        : cache.get(
            PublicCache.CATEGORIES, List.class, () -> mapper.findPublicCategories(Map.of()));
  }

  public Map<String, Object> category(Actor actor, Long id, CatalogCategoryRequest r) {
    return tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockShopForCategory(Map.of()));
          var values = args("name", r.name(), "sort_order", r.sortOrder(), "enabled", r.enabled());
          long resource;
          if (id == null) resource = MapperResults.insert(values, mapper::insertServiceCategory);
          else {
            resource = id;
            MapperResults.required(mapper.lockCategory(Map.of("id", id)));
            values.put("id", id);
            mapper.updateCategory(values);
          }
          cache.invalidate(PublicCache.CATEGORIES);
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "CATEGORY_SAVE", "category", resource, r.name());
          return args("categoryId", resource);
        });
  }

  public Map<String, Object> save(Actor actor, Long id, CatalogServiceInputRequest r) {
    return tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockShopForService(Map.of()));
          BusinessException.require(
              r.durationMinutes() % 30 == 0 && r.maxWeightKg().compareTo(r.minWeightKg()) >= 0,
              "VALIDATION_ERROR",
              "时长或体重范围错误");
          MapperResults.required(mapper.findCategory(Map.of("id", r.categoryId())));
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
          if (id == null) resource = MapperResults.insert(p, mapper::insertServiceItem);
          else {
            var current = MapperResults.required(mapper.lockService(Map.of("id", id)));
            BusinessException.require(
                r.expectedVersion() != null && id(current, "version") == r.expectedVersion(),
                "VERSION_CONFLICT",
                "服务已被修改");
            resource = id;
            p.put("id", id);
            p.put("version", r.expectedVersion());
            mapper.updateService(p);
          }
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "SERVICE_SAVE", "service", resource, r.name());
          return MapperResults.required(mapper.findSavedService(Map.of("id", resource)));
        });
  }

  public void status(Actor actor, long id, CatalogServiceStatusRequest r) {
    tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockShopForStatus(Map.of()));
          var service = MapperResults.required(mapper.lockServiceForStatus(Map.of("id", id)));
          BusinessException.require(
              id(service, "version") == r.expectedVersion(), "VERSION_CONFLICT", "服务已被修改");
          if (r.status().equals("ON_SALE"))
            MapperResults.required(
                mapper.findEnabledCategory(Map.of("id", id(service, "category_id"))));
          mapper.updateServiceStatus(
              args("status", r.status(), "version", r.expectedVersion(), "id", id));
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "SERVICE_STATUS", "service", id, r.status());
          return null;
        });
  }

  public void delete(Actor actor, long id, int expectedVersion) {
    tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockShopForStatus(Map.of()));
          var service = MapperResults.required(mapper.lockServiceForStatus(Map.of("id", id)));
          BusinessException.require(
              id(service, "version") == expectedVersion, "VERSION_CONFLICT", "服务已被修改");
          mapper.softDeleteService(Map.of("id", id));
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "SERVICE_DELETE", "service", id, "软删除服务");
          return null;
        });
  }

  public void deleteCategory(Actor actor, long id) {
    tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockShopForCategory(Map.of()));
          MapperResults.required(mapper.lockCategory(Map.of("id", id)));
          BusinessException.require(
              mapper.countCategoryServices(Map.of("id", id)) == 0,
              "CATEGORY_NOT_EMPTY",
              "请先迁移或删除分类下的服务");
          mapper.softDeleteCategory(Map.of("id", id));
          cache.invalidate(PublicCache.CATEGORIES);
          cache.invalidate(PublicCache.SERVICES);
          audit.log(actor, "CATEGORY_DELETE", "category", id, "软删除分类");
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
      List<Map<String, Object>> list = publicCatalog();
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
    return MapperResults.page(
        args("category", categoryId, "keyword", keyword == null ? null : "%" + keyword + "%"),
        page,
        size,
        mapper::findMerchantServices,
        mapper::countMerchantServices);
  }
}
