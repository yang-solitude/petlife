package com.petlife;

import static com.petlife.infrastructure.RowValues.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.petlife.catalog.CatalogService;
import com.petlife.catalog.dto.*;
import com.petlife.common.BusinessException;
import com.petlife.identity.Actor;
import com.petlife.infrastructure.*;
import com.petlife.mapper.*;
import com.petlife.order.OrderService;
import com.petlife.order.dto.*;
import com.petlife.review.ReviewService;
import com.petlife.review.dto.*;
import com.petlife.shop.ShopService;
import com.petlife.shop.dto.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Real Redis must be a separate local test server; never flush a developer's shared Redis. */
@SpringBootTest(
    properties = {
      "petlife.initialize=true",
      "petlife.demo=true",
      "petlife.owner-password=IntegrationOwner123!",
      "petlife.demo-user-password=IntegrationUser123!",
      "petlife.jwt-secret=integration-only-random-secret-32-bytes-long",
      "petlife.verification-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "petlife.jobs-enabled=false",
      "petlife.cache-enabled=true",
      "spring.data.redis.host=127.0.0.1",
      "spring.data.redis.port=16379",
      "spring.data.redis.database=15",
      "spring.data.redis.password="
    })
@ActiveProfiles("test")
@ContextConfiguration(initializers = IsolatedTestDatabase.class)
@org.springframework.context.annotation.Import(DatabaseTestConfiguration.class)
@EnabledIfEnvironmentVariable(named = "PETLIFE_REDIS_INTEGRATION", matches = "true")
class PublicRedisIntegrationTest {
  @Autowired CatalogService catalog;
  @Autowired ReviewService reviews;
  @Autowired ShopService shops;
  @Autowired PublicCache cache;
  @Autowired Transactions tx;
  @Autowired Database db;
  @Autowired StringRedisTemplate redis;
  @Autowired OrderService orders;
  @Autowired PublicCacheMapper cacheMapper;
  @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
  @MockitoSpyBean CatalogMapper catalogMapper;
  @MockitoSpyBean ReviewMapper reviewMapper;
  Actor user, owner;

  @BeforeEach
  void prepare() {
    assertThat(redis.getConnectionFactory().getConnection().ping()).isEqualTo("PONG");
    user = actor("user_a");
    owner = actor("owner");
    cache.retry();
    redis.delete(List.of(PublicCache.SHOP, PublicCache.CATEGORIES, PublicCache.SERVICES));
    tx.run(
        () -> {
          cache.invalidateReviews();
          return null;
        });
    clearInvocations(catalogMapper, reviewMapper);
  }

  Actor actor(String name) {
    var a =
        db.one(
            "SELECT id,role,token_version FROM account WHERE username=:name", Map.of("name", name));
    return new Actor(id(a, "id"), str(a, "role"), (int) id(a, "token_version"));
  }

  long revision() {
    return db.count(
        "SELECT revision FROM public_cache_revision WHERE cache_key=:key",
        Map.of("key", PublicCache.REVIEWS));
  }

  long category() {
    return id(
        catalog.category(
            owner,
            null,
            new CatalogCategoryRequest(
                "缓存测试" + UUID.randomUUID().toString().substring(0, 12), 0, true)),
        "categoryId");
  }

  CatalogServiceInputRequest input(long category, String name, Integer version) {
    return new CatalogServiceInputRequest(
        category,
        name,
        "护理介绍",
        new BigDecimal("60.00"),
        30,
        "DOG",
        new BigDecimal("0.10"),
        new BigDecimal("50.00"),
        null,
        version);
  }

  long service(long category) {
    var s = catalog.save(owner, null, input(category, "缓存服务", null));
    long id = id(s, "id");
    catalog.status(owner, id, new CatalogServiceStatusRequest("ON_SALE", (int) id(s, "version")));
    return id;
  }

  @Test
  void shopCachesHoursAndRatingButReadsOperationLive() {
    var first = catalog.shop(false);
    catalog.shop(false);
    verify(catalogMapper, times(1)).findPublicShop(anyMap());
    verify(catalogMapper, times(1)).findBusinessHours(anyMap());
    verify(catalogMapper, times(1)).summarizeReviews(anyMap());
    verify(catalogMapper, times(2)).findShopOperation(anyMap());
    assertThat(redis.getExpire(PublicCache.SHOP)).isBetween(1L, 360L);
    var current = catalog.merchantShop(owner);
    shops.save(
        owner,
        new ShopInputRequest(
            str(current, "name"),
            str(current, "address"),
            str(current, "contact_phone"),
            "已更新的门店介绍",
            null,
            (int) id(current, "version")));
    assertThat(redis.hasKey(PublicCache.SHOP)).isFalse();
    assertThat(catalog.shop(false)).containsEntry("description", "已更新的门店介绍");
    // Simulate a stale cached operation flag: the public response must still read the DB value.
    current = catalog.merchantShop(owner);
    String original = str(current, "operation_status");
    db.update(
        "UPDATE shop SET operation_status=:status WHERE id=1",
        Map.of("status", original.equals("OPEN") ? "PAUSED" : "OPEN"));
    try {
      assertThat(catalog.shop(false).get("operation_status")).isNotEqualTo(original);
    } finally {
      db.update("UPDATE shop SET operation_status=:status WHERE id=1", Map.of("status", original));
    }
    assertThat(first).containsKey("businessHours");
    var hours =
        catalogMapper.findBusinessHours(Map.of()).stream()
            .map(
                h ->
                    new ShopHourRequest(
                        ((Number) h.get("weekday")).intValue(),
                        LocalTime.parse(h.get("start_time").toString()),
                        LocalTime.parse(h.get("end_time").toString())))
            .toList();
    current = catalog.merchantShop(owner);
    shops.hours(owner, new ShopHoursRequest(hours, (int) id(current, "version")));
    assertThat(redis.hasKey(PublicCache.SHOP)).isFalse();
    assertThat(catalog.shop(false)).containsKey("businessHours");
  }

  @Test
  void categoryAndServiceDetailShareCacheAndInvalidateOnEveryMutation() {
    long category = category(), service = service(category);
    catalog.categories(false);
    catalog.categories(false);
    verify(catalogMapper, times(1)).findPublicCategories(anyMap());
    assertThat(redis.getExpire(PublicCache.CATEGORIES)).isBetween(1L, 1860L);
    clearInvocations(catalogMapper);
    catalog.services(false, null, null, null, null, null, null, 1, 20);
    catalog.publicDetail(service);
    catalog.publicDetail(service);
    verify(catalogMapper, times(1)).findPublicServices(anyMap());
    var current = catalog.detail(owner, service);
    catalog.save(owner, service, input(category, "更新后的服务", (int) id(current, "version")));
    assertThat(redis.hasKey(PublicCache.SERVICES)).isFalse();
    assertThat(catalog.publicDetail(service)).containsEntry("name", "更新后的服务");
    catalog.category(owner, category, new CatalogCategoryRequest("已改名" + category, 0, true));
    assertThat(catalog.publicDetail(service)).containsEntry("category_name", "已改名" + category);
    current = catalog.detail(owner, service);
    catalog.status(
        owner, service, new CatalogServiceStatusRequest("OFF_SALE", (int) id(current, "version")));
    assertThatThrownBy(() -> catalog.publicDetail(service)).isInstanceOf(BusinessException.class);
    current = catalog.detail(owner, service);
    catalog.status(
        owner, service, new CatalogServiceStatusRequest("ON_SALE", (int) id(current, "version")));
    catalog.publicDetail(service);
    catalog.category(owner, category, new CatalogCategoryRequest("已改名" + category, 0, false));
    assertThatThrownBy(() -> catalog.publicDetail(service)).isInstanceOf(BusinessException.class);
    catalog.category(owner, category, new CatalogCategoryRequest("已改名" + category, 0, true));
    catalog.publicDetail(service);
    current = catalog.detail(owner, service);
    catalog.delete(owner, service, (int) id(current, "version"));
    assertThatThrownBy(() -> catalog.publicDetail(service)).isInstanceOf(BusinessException.class);
    catalog.deleteCategory(owner, category);
    assertThat(redis.hasKey(PublicCache.CATEGORIES)).isFalse();
  }

  @Test
  void creatingHidingAndRestoringReviewInvalidatesPagesAndScore() {
    reviews.publicReviews(1, 5);
    reviews.publicReviews(1, 5);
    catalog.shop(false);
    catalog.shop(false);
    verify(reviewMapper, times(1)).findPublicReviews(anyMap());
    verify(reviewMapper, times(1)).countPublicReviews(anyMap());
    long previous = revision();
    String oldPage = PublicCache.REVIEWS + ":v" + previous + ":page:1:size:5";
    assertThat(redis.getExpire(oldPage)).isBetween(1L, 150L);
    long category = category(), service = service(category);
    long pet =
        db.insert(
            "pet_profile",
            args(
                "user_id",
                user.id(),
                "nickname",
                "缓存验收",
                "species",
                "DOG",
                "sex",
                "UNKNOWN",
                "weight_kg",
                new BigDecimal("5.00")));
    var start = db.now().toLocalDate().plusDays(5).atTime(11, 0).atOffset(ZoneOffset.ofHours(8));
    db.update("UPDATE shop SET operation_status='OPEN' WHERE id=1", Map.of());
    db.update(
        "UPDATE booking_slot SET capacity=capacity+1,enabled=1 WHERE start_at=:start",
        Map.of("start", start.toLocalDateTime()));
    var q = orders.quote(user, new OrderQuoteRequest(pet, service, start, null));
    long order =
        id(
            orders.create(
                user,
                new OrderCreateRequest(
                    pet,
                    service,
                    start,
                    null,
                    ((Number) q.get("serviceVersion")).intValue(),
                    (BigDecimal) q.get("originalAmount"),
                    (BigDecimal) q.get("discountAmount"),
                    (BigDecimal) q.get("payableAmount"),
                    "缓存测试"),
                UUID.randomUUID().toString()),
            "orderId");
    orders.action(user, order, "PAY", UUID.randomUUID().toString(), "");
    String code = (String) orders.detail(user, order).get("verificationCode");
    db.update(
        "UPDATE service_order SET start_at=CURRENT_TIMESTAMP(3)+INTERVAL 10"
            + " MINUTE,end_at=CURRENT_TIMESTAMP(3)+INTERVAL 40 MINUTE WHERE id=:id",
        Map.of("id", order));
    orders.action(owner, order, "CHECK_IN", UUID.randomUUID().toString(), code);
    orders.action(owner, order, "COMPLETE", UUID.randomUUID().toString(), "");
    long review =
        id(
            reviews.create(
                user, order, UUID.randomUUID().toString(), new ReviewInputRequest(5, "缓存评价验收")),
            "reviewId");
    assertThat(revision()).isEqualTo(previous + 1);
    assertThat(items(reviews.publicReviews(1, 5)))
        .anyMatch(r -> Objects.toString(r.get("id")).equals(Long.toString(review)));
    var summary = (Map<?, ?>) catalog.shop(false).get("rating");
    long count = Long.parseLong(summary.get("review_count").toString());
    reviews.moderate(owner, review, new ReviewVisibilityRequest("HIDDEN", "隐藏验收"));
    assertThat(items(reviews.publicReviews(1, 5)))
        .noneMatch(r -> Objects.toString(r.get("id")).equals(Long.toString(review)));
    summary = (Map<?, ?>) catalog.shop(false).get("rating");
    assertThat(Long.parseLong(summary.get("review_count").toString())).isEqualTo(count - 1);
    reviews.moderate(owner, review, new ReviewVisibilityRequest("VISIBLE", "恢复验收"));
    assertThat(items(reviews.publicReviews(1, 5)))
        .anyMatch(r -> Objects.toString(r.get("id")).equals(Long.toString(review)));
    assertThatThrownBy(() -> reviews.publicReviews(0, 5)).isInstanceOf(BusinessException.class);
  }

  @SuppressWarnings("unchecked")
  List<Map<String, Object>> items(Map<String, Object> page) {
    return (List<Map<String, Object>>) page.get("items");
  }

  @Test
  void lateRefillUsesOldRevisionAndRollbackDoesNotPublish() throws Exception {
    long revision = revision();
    var started = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var pool = Executors.newSingleThreadExecutor();
    try {
      var old =
          pool.submit(
              () ->
                  cache.reviews(
                      "race",
                      Map.class,
                      () -> {
                        started.countDown();
                        try {
                          if (!release.await(5, TimeUnit.SECONDS))
                            throw new AssertionError("timeout");
                        } catch (InterruptedException ex) {
                          throw new IllegalStateException(ex);
                        }
                        return Map.of("value", "old");
                      }));
      assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
      tx.run(
          () -> {
            cache.invalidateReviews();
            return null;
          });
      release.countDown();
      old.get(5, TimeUnit.SECONDS);
      assertThat(cache.reviews("race", Map.class, () -> Map.of("value", "new")))
          .containsEntry("value", "new");
      assertThat(revision()).isEqualTo(revision + 1);
      assertThatThrownBy(
              () ->
                  tx.run(
                      () -> {
                        cache.invalidateReviews();
                        cache.get(
                            "petlife:test:rollback",
                            Map.class,
                            () -> Map.of("value", "uncommitted"));
                        throw new IllegalStateException("rollback");
                      }))
          .isInstanceOf(IllegalStateException.class);
      assertThat(revision()).isEqualTo(revision + 1);
      assertThat(redis.hasKey("petlife:test:rollback")).isFalse();
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  void realConnectionFailureFallsBackAndCorruptAndNullEntriesRecover() {
    String key = "petlife:test:" + UUID.randomUUID();
    redis.opsForValue().set(key, "broken-json");
    assertThat(cache.get(key, Map.class, () -> Map.of("name", "database")))
        .containsEntry("name", "database");
    assertThat(
            cache.get(
                key,
                Map.class,
                () -> {
                  throw new AssertionError("cache miss");
                }))
        .containsEntry("name", "database");
    redis.delete(key);
    assertThat(cache.get(key, Map.class, () -> null)).isNull();
    assertThat(redis.getExpire(key)).isBetween(1L, 30L);
    assertThat(
            cache.get(
                key,
                Map.class,
                () -> {
                  throw new AssertionError("null cache miss");
                }))
        .isNull();
    redis.delete(key);

    var config =
        new org.springframework.data.redis.connection.RedisStandaloneConfiguration(
            "127.0.0.1", 16380);
    var client =
        org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration.builder()
            .commandTimeout(Duration.ofMillis(300))
            .shutdownTimeout(Duration.ZERO)
            .build();
    var factory =
        new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(
            config, client);
    factory.afterPropertiesSet();
    factory.start();
    try {
      var unavailable = new PublicCache(cacheMapper, new StringRedisTemplate(factory), json, true);
      assertThat(unavailable.get(PublicCache.SHOP, Map.class, () -> Map.of("source", "mysql")))
          .containsEntry("source", "mysql");
      assertThat(unavailable.reviews("summary", Map.class, () -> Map.of("count", 1)))
          .containsEntry("count", 1);
    } finally {
      factory.destroy();
    }
  }
}
