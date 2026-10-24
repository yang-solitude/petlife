package com.petlife;

import static com.petlife.infrastructure.Database.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.petlife.booking.BookingService;
import com.petlife.common.BusinessException;
import com.petlife.coupon.CouponService;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.order.*;
import com.petlife.payment.*;
import com.petlife.review.ReviewController;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Runs only against an explicitly supplied isolated real MySQL database; no H2 substitute. */
@SpringBootTest(
    properties = {
      "petlife.initialize=true",
      "petlife.demo=true",
      "petlife.owner-password=IntegrationOwner123!",
      "petlife.demo-user-password=IntegrationUser123!",
      "petlife.jwt-secret=integration-only-random-secret-32-bytes-long",
      "petlife.verification-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "petlife.jobs-enabled=false",
      "petlife.cache-enabled=false"
    })
@AutoConfigureMockMvc
@org.springframework.test.context.ContextConfiguration(initializers = IsolatedTestDatabase.class)
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(DatabaseTestConfiguration.class)
@EnabledIfEnvironmentVariable(named = "PETLIFE_INTEGRATION", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BackendIntegrationTest {
  @Autowired Database db;
  @Autowired OrderService orders;
  @Autowired CouponService coupons;
  @Autowired BookingService booking;
  @Autowired IdentityService identity;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired ReviewController reviews;
  @Autowired com.petlife.catalog.CatalogService catalog;
  @Autowired com.petlife.statistics.StatisticsService statistics;
  @Autowired com.petlife.shop.ShopService shopService;
  Actor user, other, owner;
  long pet, service;
  LocalDateTime start;

  @BeforeAll
  void cleanIsolatedDatabase() {
    if (!Objects.toString(System.getenv("DB_URL"), "").contains("petlife_test"))
      throw new IllegalStateException("Tests require petlife_test isolated database");
    db.update(
        "UPDATE user_coupon SET"
            + " status='AVAILABLE',locked_order_id=NULL,locked_at=NULL,used_at=NULL",
        Map.of());
    for (String table :
        List.of(
            "coupon_usage_log",
            "review",
            "refund_record",
            "payment_event",
            "payment_record",
            "order_status_log",
            "order_slot",
            "idempotency_record",
            "service_order")) db.update("DELETE FROM " + table, Map.of());
    db.update("UPDATE booking_slot SET reserved_count=0,capacity=3,enabled=1", Map.of());
  }

  @BeforeEach
  void setup() {
    user = actor("user_a");
    other = actor("user_b");
    owner = actor("owner");
    pet =
        db.insert(
            "pet_profile",
            args(
                "user_id",
                user.id(),
                "nickname",
                "test-" + UUID.randomUUID().toString().substring(0, 20),
                "species",
                "DOG",
                "sex",
                "UNKNOWN",
                "weight_kg",
                new BigDecimal("5.00")));
    service =
        id(
            db.one(
                "SELECT id FROM service_item WHERE pet_species='DOG' AND duration_minutes=60 ORDER"
                    + " BY id LIMIT 1",
                Map.of()),
            "id");
    start = db.now().toLocalDate().plusDays(3).atTime(10, 0);
  }

  Actor actor(String name) {
    var a =
        db.one(
            "SELECT id,role,token_version FROM account WHERE username=:name", Map.of("name", name));
    return new Actor(id(a, "id"), str(a, "role"), (int) id(a, "token_version"));
  }

  String key() {
    return UUID.randomUUID().toString();
  }

  com.petlife.order.dto.OrderCreateRequest input(long p, LocalDateTime s, Long coupon) {
    var quote =
        orders.quote(
            user,
            new com.petlife.order.dto.OrderQuoteRequest(
                p, service, s.atOffset(ZoneOffset.ofHours(8)), coupon));
    return new com.petlife.order.dto.OrderCreateRequest(
        p,
        service,
        s.atOffset(ZoneOffset.ofHours(8)),
        coupon,
        ((Number) quote.get("serviceVersion")).intValue(),
        (BigDecimal) quote.get("originalAmount"),
        (BigDecimal) quote.get("discountAmount"),
        (BigDecimal) quote.get("payableAmount"),
        "integration");
  }

  long order(long p, LocalDateTime s, Long coupon) {
    return id(orders.create(user, input(p, s, coupon), key()), "orderId");
  }

  void cancel(long id) {
    orders.action(owner, id, "CANCEL", key(), "测试清理");
  }

  long template(int stock, BigDecimal face, LocalDateTime validTo) {
    var now = db.now();
    return db.insert(
        "coupon_template",
        args(
            "name",
            "test-" + key(),
            "threshold_amount",
            new BigDecimal("100.00"),
            "face_value",
            face,
            "total_stock",
            stock,
            "claim_from",
            now.minusDays(1),
            "claim_to",
            now.plusDays(1),
            "valid_from",
            now.minusDays(1),
            "valid_to",
            validTo,
            "status",
            "PUBLISHED"));
  }

  void authenticate(Actor a) {
    var jwt =
        Jwt.withTokenValue("internal-test")
            .header("alg", "HS256")
            .subject(Long.toString(a.id()))
            .claim("role", a.role())
            .claim("tokenVersion", a.tokenVersion())
            .build();
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
  }

  void concurrent(int n, IntConsumer task) throws Exception {
    var executor = Executors.newFixedThreadPool(n);
    var ready = new CountDownLatch(n);
    var go = new CountDownLatch(1);
    List<Future<?>> futures = new ArrayList<>();
    try {
      for (int i = 0; i < n; i++) {
        final int index = i;
        futures.add(
            executor.submit(
                () -> {
                  ready.countDown();
                  try {
                    go.await();
                    task.accept(index);
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                  }
                }));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      for (var future : futures) future.get(45, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @Order(1)
  void migrationsAndSingletonConstraints() {
    assertThat(db.count("SELECT COUNT(*) FROM flyway_schema_history WHERE success=1", Map.of()))
        .isEqualTo(3);
    assertThatThrownBy(
            () ->
                db.update(
                    "INSERT INTO shop(id,owner_account_id,name,address,contact_phone)"
                        + " VALUES(2,:id,'x','x','x')",
                    Map.of("id", other.id())))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(
            () ->
                db.insert(
                    "account",
                    args(
                        "username",
                        "second_owner",
                        "password_hash",
                        "x",
                        "nickname",
                        "x",
                        "role",
                        "MERCHANT")))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Test
  @Order(2)
  void overbookingTwentyWriters() throws Exception {
    var candidate = start.plusHours(2);
    db.update(
        "UPDATE booking_slot SET capacity=1 WHERE start_at>=:s AND start_at<:e",
        args("s", candidate, "e", candidate.plusHours(1)));
    List<Long> pets = new ArrayList<>();
    List<Long> wins = new CopyOnWriteArrayList<>();
    AtomicInteger rejected = new AtomicInteger();
    for (int i = 0; i < 20; i++)
      pets.add(
          db.insert(
              "pet_profile",
              args(
                  "user_id",
                  user.id(),
                  "nickname",
                  "race" + i,
                  "species",
                  "DOG",
                  "sex",
                  "UNKNOWN",
                  "weight_kg",
                  new BigDecimal("5.00"))));
    var base = input(pets.get(0), candidate, null);
    concurrent(
        20,
        i -> {
          try {
            var r =
                new com.petlife.order.dto.OrderCreateRequest(
                    pets.get(i),
                    service,
                    base.startAt(),
                    null,
                    base.expectedServiceVersion(),
                    base.expectedOriginalAmount(),
                    base.expectedDiscountAmount(),
                    base.expectedPayableAmount(),
                    "race");
            wins.add(id(orders.create(user, r, key()), "orderId"));
          } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo("SLOT_UNAVAILABLE");
            rejected.incrementAndGet();
          }
        });
    assertThat(wins).hasSize(1);
    assertThat(rejected.get()).isEqualTo(19);
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM booking_slot WHERE start_at>=:s AND start_at<:e AND"
                    + " reserved_count=1",
                args("s", candidate, "e", candidate.plusHours(1))))
        .isEqualTo(2);
    cancel(wins.get(0));
  }

  @Test
  @Order(3)
  void partialSlicesAndDuplicateRequestsRollback() throws Exception {
    var candidate = start.plusHours(4);
    db.update(
        "UPDATE booking_slot SET capacity=CASE WHEN start_at=:second THEN 0 ELSE 3 END WHERE"
            + " start_at>=:s AND start_at<:e",
        args("second", candidate.plusMinutes(30), "s", candidate, "e", candidate.plusHours(1)));
    var request = input(pet, candidate, null);
    assertThatThrownBy(() -> orders.create(user, request, key()))
        .isInstanceOf(BusinessException.class);
    assertThat(
            db.count(
                "SELECT SUM(reserved_count) FROM booking_slot WHERE start_at>=:s AND start_at<:e",
                args("s", candidate, "e", candidate.plusHours(1))))
        .isZero();
    db.update(
        "UPDATE booking_slot SET capacity=3 WHERE start_at>=:s AND start_at<:e",
        args("s", candidate, "e", candidate.plusHours(1)));
    String same = key();
    List<Long> ids = new CopyOnWriteArrayList<>();
    concurrent(6, i -> ids.add(id(orders.create(user, request, same), "orderId")));
    assertThat(ids.stream().distinct().count()).isEqualTo(1);
    var changed =
        new com.petlife.order.dto.OrderCreateRequest(
            pet,
            service,
            request.startAt(),
            null,
            request.expectedServiceVersion(),
            request.expectedOriginalAmount(),
            request.expectedDiscountAmount(),
            request.expectedPayableAmount(),
            "different");
    assertThatThrownBy(() -> orders.create(user, changed, same))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("IDEMPOTENCY_KEY_REUSED");
    cancel(ids.get(0));
    assertThat(id(orders.create(user, request, same), "orderId")).isEqualTo(ids.get(0));
  }

  @Test
  @Order(4)
  void paidCancellationRefundsAndReturnsOriginalCoupon() {
    long t = template(1, new BigDecimal("20.00"), db.now().plusDays(3));
    long c = ((Number) coupons.claim(user, t, key()).get("userCouponId")).longValue();
    long id = order(pet, start, c);
    assertThat(db.one("SELECT status FROM user_coupon WHERE id=:id", Map.of("id", c)).get("status"))
        .isEqualTo("LOCKED");
    orders.action(user, id, "PAY", key(), "");
    orders.action(user, id, "PAY", key(), "");
    assertThat(db.count("SELECT COUNT(*) FROM payment_record WHERE order_id=:id", Map.of("id", id)))
        .isOne();
    orders.action(user, id, "CANCEL", key(), "行程改变");
    orders.action(user, id, "CANCEL", key(), "再次取消");
    assertThat(
            money(
                db.one("SELECT amount FROM refund_record WHERE order_id=:id", Map.of("id", id)),
                "amount"))
        .isEqualByComparingTo("100.00");
    assertThat(db.one("SELECT status FROM user_coupon WHERE id=:id", Map.of("id", c)).get("status"))
        .isEqualTo("AVAILABLE");
    assertThat(
            db.count(
                "SELECT SUM(reserved_count) FROM booking_slot WHERE start_at>=:s AND start_at<:e",
                args("s", start, "e", start.plusHours(1))))
        .isZero();
  }

  @Test
  @Order(5)
  void expiredPaymentCommitsCleanupBeforeError() {
    long id = order(pet, start, null);
    db.update(
        "UPDATE service_order SET created_at=CURRENT_TIMESTAMP(3)-INTERVAL 20"
            + " MINUTE,payment_deadline=CURRENT_TIMESTAMP(3)-INTERVAL 1 MINUTE WHERE id=:id",
        Map.of("id", id));
    assertThatThrownBy(() -> orders.action(user, id, "PAY", key(), ""))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("PAYMENT_EXPIRED");
    assertThat(
            str(
                db.one(
                    "SELECT status,capacity_state FROM service_order WHERE id=:id",
                    Map.of("id", id)),
                "status"))
        .isEqualTo("CLOSED");
    orders.settleOne(id);
    assertThat(
            db.count(
                "SELECT SUM(reserved_count) FROM booking_slot WHERE start_at>=:s AND start_at<:e",
                args("s", start, "e", start.plusHours(1))))
        .isZero();
  }

  @Test
  @Order(6)
  void paymentEventsDeduplicatedAndMismatchRejected() {
    long id = order(pet, start, null);
    var event = new PaymentGateway.Success("event-" + key(), id, new BigDecimal("120.00"));
    orders.acceptMockEvent(user, event);
    orders.acceptMockEvent(user, event);
    assertThat(db.count("SELECT COUNT(*) FROM payment_record WHERE order_id=:id", Map.of("id", id)))
        .isOne();
    assertThatThrownBy(
            () ->
                orders.acceptMockEvent(
                    user, new PaymentGateway.Success(event.eventId(), id, new BigDecimal("1.00"))))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("PAYMENT_EVENT_MISMATCH");
    cancel(id);
  }

  @Test
  @Order(7)
  void couponClaimInventoryAndSameCouponExclusion() throws Exception {
    long t = template(5, new BigDecimal("20.00"), db.now().plusDays(3));
    AtomicInteger success = new AtomicInteger();
    List<Actor> actors = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      long id =
          db.insert(
              "account",
              args(
                  "username",
                  "race_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                  "password_hash",
                  "not-a-login-hash",
                  "nickname",
                  "race",
                  "role",
                  "USER"));
      actors.add(new Actor(id, "USER", 0));
    }
    concurrent(
        20,
        i -> {
          try {
            coupons.claim(actors.get(i), t, key());
            success.incrementAndGet();
          } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo("COUPON_OUT_OF_STOCK");
          }
        });
    assertThat(success.get()).isEqualTo(5);
    assertThat(
            id(
                db.one("SELECT issued_count FROM coupon_template WHERE id=:id", Map.of("id", t)),
                "issued_count"))
        .isEqualTo(5);
    long mine = template(2, new BigDecimal("20.00"), db.now().plusMinutes(5));
    long c = ((Number) coupons.claim(user, mine, key()).get("userCouponId")).longValue();
    assertThatThrownBy(() -> coupons.claim(user, mine, key()))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("COUPON_ALREADY_CLAIMED");
    var request = input(pet, start, c);
    long id = id(orders.create(user, request, key()), "orderId");
    assertThat(
            time(
                db.one("SELECT payment_deadline FROM service_order WHERE id=:id", Map.of("id", id)),
                "payment_deadline"))
        .isBefore(db.now().plusMinutes(6));
    assertThatThrownBy(() -> input(pet, start.plusHours(2), c))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("COUPON_UNAVAILABLE");
    cancel(id);
  }

  @Test
  @Order(8)
  void fullLifecycleReviewAndHiddenScore() throws Exception {
    long id = order(pet, start, null);
    orders.action(user, id, "PAY", key(), "");
    String code = (String) orders.detail(user, id).get("verificationCode");
    assertThat(orders.detail(owner, id)).doesNotContainKey("verificationCode");
    // Test fixture moves only the planned interval to the check-in window; production exposes no
    // such API.
    db.update(
        "UPDATE service_order SET start_at=CURRENT_TIMESTAMP(3)+INTERVAL 10"
            + " MINUTE,end_at=CURRENT_TIMESTAMP(3)+INTERVAL 70 MINUTE WHERE id=:id",
        Map.of("id", id));
    orders.action(owner, id, "CHECK_IN", key(), code);
    orders.action(owner, id, "CHECK_IN", key(), code);
    orders.action(owner, id, "COMPLETE", key(), "");
    authenticate(user);
    Map<String, Object> review =
        (Map<String, Object>)
            reviews.create(id, key(), new com.petlife.review.dto.ReviewInputRequest(5, "服务很好")).data();
    long reviewId = ((Number) review.get("reviewId")).longValue();
    assertThatThrownBy(() -> reviews.create(id, key(), new com.petlife.review.dto.ReviewInputRequest(4, "重复评价")))
        .isInstanceOf(BusinessException.class);
    authenticate(owner);
    reviews.moderate(reviewId, new com.petlife.review.dto.ReviewVisibilityRequest("HIDDEN", "测试治理"));
    SecurityContextHolder.clearContext();
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM review WHERE id=:id AND visibility='VISIBLE'",
                Map.of("id", reviewId)))
        .isZero();
    assertThat(
            db.count(
                "SELECT SUM(reserved_count) FROM booking_slot WHERE start_at>=:s AND start_at<:e",
                args("s", start, "e", start.plusHours(1))))
        .isEqualTo(2);
  }

  @Test
  @Order(9)
  void httpSecurityWireContractAndOpenApi() throws Exception {
    String token = identity.login("user_a", "IntegrationUser123!").accessToken().toString();
    mvc.perform(get("/api/v1/public/shop"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.traceId").isNotEmpty());
    mvc.perform(get("/api/v1/merchant/orders").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/me/pets").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].id").isString());
    String otherToken =
        identity.login("user_b", "IntegrationUser123!").accessToken().toString();
    mvc.perform(get("/api/v1/me/pets/" + pet).header("Authorization", "Bearer " + otherToken))
        .andExpect(status().isNotFound());
    mvc.perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/v1/me/orders']").exists());
    identity.logout(other);
    mvc.perform(get("/api/v1/profile").header("Authorization", "Bearer " + otherToken))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @Order(10)
  void paymentCancellationRaceHasOneLegalOutcome() throws Exception {
    long id = order(pet, start.plusHours(7), null);
    List<String> outcomes = new CopyOnWriteArrayList<>();
    concurrent(
        2,
        i -> {
          try {
            orders.action(
                i == 0 ? user : owner, id, i == 0 ? "PAY" : "CANCEL", key(), i == 0 ? "" : "经营异常");
            outcomes.add("OK");
          } catch (BusinessException ex) {
            assertThat(ex.code()).isEqualTo("ORDER_STATE_CONFLICT");
            outcomes.add("CONFLICT");
          }
        });
    var o =
        db.one(
            "SELECT status,payment_status,capacity_state FROM service_order WHERE id=:id",
            Map.of("id", id));
    assertThat(str(o, "status")).isEqualTo("CANCELLED");
    assertThat(str(o, "payment_status")).isIn("UNPAID", "REFUNDED");
    assertThat(db.count("SELECT COUNT(*) FROM payment_record WHERE order_id=:id", Map.of("id", id)))
        .isLessThanOrEqualTo(1);
    long payments =
        db.count("SELECT COUNT(*) FROM payment_record WHERE order_id=:id", Map.of("id", id));
    assertThat(db.count("SELECT COUNT(*) FROM refund_record WHERE order_id=:id", Map.of("id", id)))
        .isEqualTo(payments);
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM order_status_log WHERE order_id=:id AND"
                    + " to_status='CANCELLED'",
                Map.of("id", id)))
        .isOne();
  }

  @Test
  @Order(11)
  void petOverlapCapacityGuardAndSnapshot() {
    long id = order(pet, start.plusHours(5), null);
    String name =
        str(
            db.one(
                "SELECT service_name_snapshot FROM service_order WHERE id=:id", Map.of("id", id)),
            "service_name_snapshot");
    assertThatThrownBy(
            () -> orders.create(user, input(pet, start.plusHours(5).plusMinutes(30), null), key()))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("PET_BOOKING_OVERLAP");
    var slots =
        new com.petlife.booking.dto.BookingSlotsRequest(
            start.toLocalDate(),
            List.of(
                new com.petlife.booking.dto.BookingSlotRequest(
                    start.plusHours(5).toLocalTime(), 0, true)));
    assertThatThrownBy(() -> booking.configure(owner, slots))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("CAPACITY_BELOW_RESERVED");
    db.update(
        "UPDATE service_item SET name='updated-name',version=version+1 WHERE id=:id",
        Map.of("id", service));
    assertThat(
            str(
                db.one(
                    "SELECT service_name_snapshot FROM service_order WHERE id=:id",
                    Map.of("id", id)),
                "service_name_snapshot"))
        .isEqualTo(name);
    db.update("UPDATE service_item SET name=:name WHERE id=:id", args("name", name, "id", service));
    cancel(id);
  }

  @Test
  @Order(12)
  void noShowReleasesOnceWithoutRefundOrCouponReturn() {
    long t = template(1, new BigDecimal("20.00"), db.now().plusDays(3));
    long c = ((Number) coupons.claim(user, t, key()).get("userCouponId")).longValue();
    long id = order(pet, start.plusHours(6), c);
    orders.action(user, id, "PAY", key(), "");
    db.update(
        "UPDATE service_order SET start_at=CURRENT_TIMESTAMP(3)-INTERVAL 16"
            + " MINUTE,end_at=CURRENT_TIMESTAMP(3)+INTERVAL 44 MINUTE WHERE id=:id",
        Map.of("id", id));
    orders.action(owner, id, "NO_SHOW", key(), "");
    orders.action(owner, id, "NO_SHOW", key(), "");
    assertThat(
            str(
                db.one("SELECT status FROM service_order WHERE id=:id", Map.of("id", id)),
                "status"))
        .isEqualTo("NO_SHOW");
    assertThat(db.count("SELECT COUNT(*) FROM refund_record WHERE order_id=:id", Map.of("id", id)))
        .isZero();
    assertThat(
            str(db.one("SELECT status FROM user_coupon WHERE id=:id", Map.of("id", c)), "status"))
        .isEqualTo("USED");
  }

  @Test
  @Order(13)
  void fullDiscountStillRequiresPaymentAndZeroRefund() {
    long t = template(1, new BigDecimal("500.00"), db.now().plusDays(3));
    long c = ((Number) coupons.claim(user, t, key()).get("userCouponId")).longValue();
    long id = order(pet, start.plusHours(8), c);
    assertThat(
            str(
                db.one("SELECT status FROM service_order WHERE id=:id", Map.of("id", id)),
                "status"))
        .isEqualTo("PENDING_PAYMENT");
    orders.action(user, id, "PAY", key(), "");
    cancel(id);
    assertThat(
            money(
                db.one("SELECT amount FROM refund_record WHERE order_id=:id", Map.of("id", id)),
                "amount"))
        .isEqualByComparingTo("0.00");
  }

  @Test
  @Order(14)
  void faultAfterFirstSliceUpdateRollsBackAllChanges() {
    var candidate = start.plusHours(9);
    var request = input(pet, candidate, null);
    long second =
        id(
            db.one(
                "SELECT id FROM booking_slot WHERE start_at=:s",
                Map.of("s", candidate.plusMinutes(30))),
            "id");
    db.update(
        "CREATE TRIGGER test_injected_capacity_failure BEFORE UPDATE ON booking_slot FOR EACH ROW"
            + " BEGIN IF OLD.id="
            + second
            + " AND NEW.reserved_count>OLD.reserved_count THEN SIGNAL SQLSTATE '45000' SET"
            + " MESSAGE_TEXT='injected capacity failure'; END IF; END",
        Map.of());
    try {
      assertThatThrownBy(() -> orders.create(user, request, key()))
          .isInstanceOf(org.springframework.dao.DataAccessException.class);
      assertThat(
              db.count(
                  "SELECT SUM(reserved_count) FROM booking_slot WHERE start_at>=:s AND start_at<:e",
                  args("s", candidate, "e", candidate.plusHours(1))))
          .isZero();
      assertThat(
              db.count(
                  "SELECT COUNT(*) FROM service_order WHERE pet_id=:pet AND start_at=:s",
                  args("pet", pet, "s", candidate)))
          .isZero();
    } finally {
      db.update("DROP TRIGGER test_injected_capacity_failure", Map.of());
    }
  }

  @Test
  @Order(16)
  void returnedCouponCannotBeReleasedByOldOrderAndExpiresWithAudit() {
    long template = template(1, new BigDecimal("20.00"), db.now().plusDays(1));
    long coupon = id(coupons.claim(user, template, key()), "userCouponId");
    long first = order(pet, start.plusHours(4), coupon);
    cancel(first);
    long second = order(pet, start.plusHours(6), coupon);
    var old = db.one("SELECT * FROM service_order WHERE id=:id", Map.of("id", first));
    coupons.release(old, owner, db.now());
    var held = db.one("SELECT * FROM user_coupon WHERE id=:id", Map.of("id", coupon));
    assertThat(str(held, "status")).isEqualTo("LOCKED");
    assertThat(id(held, "locked_order_id")).isEqualTo(second);
    cancel(second);
    db.update(
        "UPDATE coupon_template SET claim_to=CURRENT_TIMESTAMP(3)-INTERVAL 2"
            + " HOUR,valid_to=CURRENT_TIMESTAMP(3)-INTERVAL 1 HOUR WHERE id=:id",
        Map.of("id", template));
    coupons.expire();
    coupons.expire();
    assertThat(
            str(db.one("SELECT * FROM user_coupon WHERE id=:id", Map.of("id", coupon)), "status"))
        .isEqualTo("EXPIRED");
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM coupon_usage_log WHERE user_coupon_id=:id AND"
                    + " action='EXPIRE'",
                Map.of("id", coupon)))
        .isOne();
  }

  @Test
  @Order(17)
  void uploadedImagesValidateContentAndOwnership() throws Exception {
    String authorization =
        "Bearer " + identity.login("user_a", "IntegrationUser123!").accessToken();
    String stranger =
        "Bearer " + identity.login("user_b", "IntegrationUser123!").accessToken();
    var image = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var bytes = new java.io.ByteArrayOutputStream();
    javax.imageio.ImageIO.write(image, "png", bytes);
    var upload =
        new org.springframework.mock.web.MockMultipartFile(
            "file", "../../image.png", "image/png", bytes.toByteArray());
    var result =
        json.readTree(
            mvc.perform(
                    multipart("/api/v1/files/images")
                        .file(upload)
                        .param("purpose", "AVATAR")
                        .header("Authorization", authorization))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    String asset = result.path("data").path("assetId").asText();
    mvc.perform(get("/api/v1/files/" + asset).header("Authorization", authorization))
        .andExpect(status().isOk())
        .andExpect(content().bytes(bytes.toByteArray()));
    mvc.perform(get("/api/v1/files/" + asset).header("Authorization", stranger))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/public/files/" + asset)).andExpect(status().isNotFound());
    mvc.perform(
            patch("/api/v1/profile")
                .header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(args("nickname", "图片测试", "avatarAssetId", asset))))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/public/files/" + asset))
        .andExpect(status().isOk())
        .andExpect(content().contentType("image/png"));
    var invalid =
        new org.springframework.mock.web.MockMultipartFile(
            "file",
            "fake.png",
            "image/png",
            "not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    mvc.perform(
            multipart("/api/v1/files/images")
                .file(invalid)
                .param("purpose", "AVATAR")
                .header("Authorization", authorization))
        .andExpect(status().isBadRequest());
    mvc.perform(
            multipart("/api/v1/files/images")
                .file(upload)
                .param("purpose", "SHOP")
                .header("Authorization", authorization))
        .andExpect(status().isForbidden());
  }

  @Test
  @Order(18)
  void statisticsUseHalfOpenWindowsAndAllowNegativeNetReceipts() throws Exception {
    long id = order(pet, start.plusHours(7), null);
    orders.action(user, id, "PAY", key(), "");
    cancel(id);
    db.update(
        "UPDATE payment_record SET paid_at='2020-01-01 23:59:59' WHERE order_id=:id",
        Map.of("id", id));
    db.update(
        "UPDATE refund_record SET refunded_at='2020-01-02 00:00:00' WHERE order_id=:id",
        Map.of("id", id));
    String merchant =
        "Bearer " + identity.merchantLogin("owner", "IntegrationOwner123!").accessToken();
    mvc.perform(
            get("/api/v1/merchant/statistics/overview")
                .param("from", "2020-01-02T00:00:00+08:00")
                .param("to", "2020-01-03T00:00:00+08:00")
                .header("Authorization", merchant))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.payments.count").value(0))
        .andExpect(jsonPath("$.data.refunds.count").value(1))
        .andExpect(jsonPath("$.data.netReceipts").value("-120.00"));
    mvc.perform(
            get("/api/v1/merchant/statistics/overview")
                .param("from", "2020-01-01T00:00:00+08:00")
                .param("to", "2020-01-02T00:00:00+08:00")
                .header("Authorization", merchant))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.payments.count").value(1))
        .andExpect(jsonPath("$.data.refunds.count").value(0))
        .andExpect(jsonPath("$.data.netReceipts").value("120.00"));
  }

  @Test
  @Order(15)
  void realHttpBookingToReviewAndManagement() throws Exception {
    String token = identity.login("user_a", "IntegrationUser123!").accessToken().toString();
    String merchantToken =
        identity.merchantLogin("owner", "IntegrationOwner123!").accessToken().toString();
    String authorization = "Bearer " + token;
    String merchant = "Bearer " + merchantToken;
    var p =
        json.readTree(
                mvc.perform(
                        post("/api/v1/me/pets")
                            .header("Authorization", authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                "{\"nickname\":\"HTTP宠物\",\"species\":\"DOG\",\"sex\":\"UNKNOWN\",\"weightKg\":\"5.00\"}"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .path("data")
            .path("petId")
            .asText();
    var request =
        args(
            "petId",
            p,
            "serviceId",
            Long.toString(service),
            "startAt",
            start.plusHours(10).atOffset(ZoneOffset.ofHours(8)).toString());
    var quote =
        json.readTree(
                mvc.perform(
                        post("/api/v1/me/order-quotes")
                            .header("Authorization", authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .path("data");
    request.put("expectedServiceVersion", quote.path("serviceVersion").asInt());
    request.put("expectedOriginalAmount", quote.path("originalAmount").asText());
    request.put("expectedDiscountAmount", quote.path("discountAmount").asText());
    request.put("expectedPayableAmount", quote.path("payableAmount").asText());
    var created =
        json.readTree(
                mvc.perform(
                        post("/api/v1/me/orders")
                            .header("Authorization", authorization)
                            .header("Idempotency-Key", key())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.payableAmount").value("120.00"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .path("data");
    long id = created.path("orderId").asLong();
    var paid =
        json.readTree(
                mvc.perform(
                        post("/api/v1/me/orders/" + id + "/mock-payment")
                            .header("Authorization", authorization)
                            .header("Idempotency-Key", key()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("PENDING_SERVICE"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .path("data");
    String code = paid.path("verificationCode").asText();
    assertThat(code).hasSizeGreaterThan(20);
    mvc.perform(get("/api/v1/merchant/orders/" + id).header("Authorization", merchant))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.verificationCode").doesNotExist());
    db.update(
        "UPDATE service_order SET start_at=CURRENT_TIMESTAMP(3)+INTERVAL 5"
            + " MINUTE,end_at=CURRENT_TIMESTAMP(3)+INTERVAL 65 MINUTE WHERE id=:id",
        Map.of("id", id));
    mvc.perform(
            post("/api/v1/merchant/orders/" + id + "/check-in")
                .header("Authorization", merchant)
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("verificationCode", code))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("IN_SERVICE"));
    mvc.perform(
            post("/api/v1/merchant/orders/" + id + "/complete")
                .header("Authorization", merchant)
                .header("Idempotency-Key", key()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    mvc.perform(
            post("/api/v1/me/orders/" + id + "/review")
                .header("Authorization", authorization)
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":5,\"content\":\"HTTP闭环完成\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reviewId").isString());
    mvc.perform(get("/api/v1/merchant/statistics/overview").header("Authorization", merchant))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.netReceipts").isString());
    mvc.perform(
            put("/api/v1/merchant/customers/" + owner.id() + "/enabled")
                .header("Authorization", merchant)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false,\"reason\":\"invalid\"}"))
        .andExpect(status().isNotFound());
  }

  @Test
  @Order(19)
  void loginEntrancesEnforceRolesAndRegistrationPersistsHashedPassword() throws Exception {
    String ownerCredentials = json.writeValueAsString(args("username", "owner", "password", "IntegrationOwner123!"));
    String userCredentials = json.writeValueAsString(args("username", "user_a", "password", "IntegrationUser123!"));
    mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(ownerCredentials))
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LOGIN_ROLE_MISMATCH"));
    mvc.perform(post("/api/v1/auth/merchant/login").contentType(MediaType.APPLICATION_JSON).content(userCredentials))
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LOGIN_ROLE_MISMATCH"));
    mvc.perform(post("/api/v1/auth/merchant/login").contentType(MediaType.APPLICATION_JSON).content(ownerCredentials))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.account.role").value("MERCHANT"));
    mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(userCredentials))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.account.role").value("USER"));
    String name = "registered_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(args("username", name, "password", "CustomerRegister123!", "nickname", "注册顾客"))))
        .andExpect(status().isOk());
    var saved = db.one("SELECT role,password_hash FROM account WHERE username=:name", Map.of("name", name));
    assertThat(saved.get("role")).isEqualTo("USER");
    assertThat(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("CustomerRegister123!", saved.get("password_hash").toString())).isTrue();
    mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(args("username", name, "password", "CustomerRegister123!"))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.account.role").value("USER"));
    mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(args("username", name + "_x", "password", "CustomerRegister123!", "nickname", "顾客", "role", "MERCHANT"))))
        .andExpect(status().isBadRequest());
  }

  @Test
  @Order(20)
  void catalogChangesPreserveOrdersAndStopNewBookings() {
    long originalService=service;
    long category=id(catalog.category(owner,null,new com.petlife.catalog.dto.CatalogCategoryRequest("catalog-"+key(),0,true)),"categoryId");
    var created=catalog.save(owner,null,new com.petlife.catalog.dto.CatalogServiceInputRequest(category,"护理项目","测试说明",new BigDecimal("120.00"),60,"DOG",new BigDecimal("0.10"),new BigDecimal("50.00"),null,null));
    service=id(created,"id");
    start=db.now().toLocalDate().plusDays(8).atTime(11,0);
    try {
      catalog.status(owner,service,new com.petlife.catalog.dto.CatalogServiceStatusRequest("ON_SALE",0));
      long order=order(pet,start,null);
      assertThatThrownBy(()->catalog.deleteCategory(owner,category)).isInstanceOf(BusinessException.class).hasMessageContaining("迁移");
      catalog.save(owner,service,new com.petlife.catalog.dto.CatalogServiceInputRequest(category,"新名称","说明",new BigDecimal("150.00"),90,"DOG",new BigDecimal("0.10"),new BigDecimal("50.00"),null,1));
      assertThat(orders.detail(user,order)).containsEntry("service_name_snapshot","护理项目").containsEntry("duration_minutes_snapshot",60);
      assertThat(money(orders.detail(user,order),"payable_amount")).isEqualByComparingTo("120.00");
      catalog.category(owner,category,new com.petlife.catalog.dto.CatalogCategoryRequest("catalog-"+key(),0,false));
      assertThatThrownBy(()->booking.availability(user,service,pet,start.toLocalDate())).isInstanceOf(BusinessException.class);
      @SuppressWarnings("unchecked") var publicServices=(Map<String,Object>)catalog.services(false,category,null,null,null,null,null,1,20);
      assertThat(publicServices.get("items")).isEqualTo(List.of());
      catalog.delete(owner,service,2);
      assertThatThrownBy(()->input(pet,start.plusHours(3),null)).isInstanceOf(BusinessException.class);
      orders.action(user,order,"PAY",key(),"");
      var cancelled=orders.action(user,order,"CANCEL",key(),"顾客填写的原因");
      assertThat(cancelled).containsEntry("status","CANCELLED").containsEntry("payment_status","REFUNDED").containsEntry("cancel_reason","顾客填写的原因");
      catalog.deleteCategory(owner,category);
      assertThatThrownBy(()->catalog.category(owner,category,new com.petlife.catalog.dto.CatalogCategoryRequest("不能恢复",0,true))).isInstanceOf(BusinessException.class);
    } finally { service=originalService; }
  }

  @Test
  @Order(21)
  void restDaysAndCapacityChangesReturnConflictingOrders() {
    start=db.now().toLocalDate().plusDays(9).atTime(11,0);
    long order=order(pet,start,null);
    var day=start.toLocalDate();
    assertThatThrownBy(()->booking.configureDay(owner,new com.petlife.booking.dto.BookingDayRequest(day,true,"休息")))
        .isInstanceOfSatisfying(BusinessException.class,e->{assertThat(e.code()).isEqualTo("ACTIVE_BOOKING_ON_REST_DAY");assertThat(e.details()).isNotNull();});
    assertThatThrownBy(()->booking.configure(owner,new com.petlife.booking.dto.BookingSlotsRequest(day,List.of(new com.petlife.booking.dto.BookingSlotRequest(start.toLocalTime(),0,true)))))
        .isInstanceOfSatisfying(BusinessException.class,e->{assertThat(e.code()).isEqualTo("CAPACITY_BELOW_RESERVED");assertThat(e.details()).isNotNull();});
    var shop=catalog.merchantShop(owner);
    assertThatThrownBy(()->shopService.hours(owner,new com.petlife.shop.dto.ShopHoursRequest(List.of(),(int)id(shop,"version"))))
        .isInstanceOfSatisfying(BusinessException.class,e->{assertThat(e.code()).isEqualTo("ACTIVE_BOOKING_OUTSIDE_HOURS");assertThat(e.details()).isNotNull();});
    cancel(order);
    booking.configureDay(owner,new com.petlife.booking.dto.BookingDayRequest(day,true,"指定日期休息"));
    assertThat(booking.availability(user,service,pet,day)).containsEntry("reason","SHOP_REST_DAY");
    assertThatThrownBy(()->input(pet,start,null)).isInstanceOf(BusinessException.class).hasMessageContaining("休息");
    booking.configureDay(owner,new com.petlife.booking.dto.BookingDayRequest(day,false,""));
    assertThat(booking.availability(user,service,pet,day).get("starts")).isNotNull();
  }

  @Test
  @Order(22)
  void customerReportsIncludeAllPagesAndEnforceOwnership() throws Exception {
    start=db.now().toLocalDate().plusDays(10).atTime(11,0);
    for(int i=0;i<25;i++){ long id=order(pet,start,null); cancel(id); }
    var list=orders.list(user,"CANCELLED",start.toLocalDate(),start.toLocalDate(),null,1,20);
    assertThat(((List<?>)list.get("items"))).hasSize(20);
    assertThat(((Number)list.get("total")).longValue()).isEqualTo(25);
    var report=statistics.customerOverview(user,start.toLocalDate().atStartOfDay().atOffset(ZoneOffset.ofHours(8)),start.toLocalDate().plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(8)));
    assertThat(((Number)report.get("appointmentCount")).longValue()).isEqualTo(25);
    var otherReport=statistics.customerOverview(other,start.toLocalDate().atStartOfDay().atOffset(ZoneOffset.ofHours(8)),start.toLocalDate().plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(8)));
    assertThat(((Number)otherReport.get("appointmentCount")).longValue()).isZero();
    String authorization="Bearer "+identity.login("user_a","IntegrationUser123!").accessToken();
    mvc.perform(get("/api/v1/me/statistics/overview").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.data.payments.amount").isString());
    String merchant="Bearer "+identity.merchantLogin("owner","IntegrationOwner123!").accessToken();
    mvc.perform(get("/api/v1/me/statistics/overview").header("Authorization",merchant)).andExpect(status().isForbidden());
  }

  @Test
  @Order(23)
  void listActionsMatchDetailAndHonorCancellationWindow() {
    start=db.now().toLocalDate().plusDays(11).atTime(11,0);
    long id=order(pet,start,null);
    orders.action(user,id,"PAY",key(),"");
    db.update("UPDATE service_order SET start_at=CURRENT_TIMESTAMP(3)+INTERVAL 60 MINUTE,end_at=CURRENT_TIMESTAMP(3)+INTERVAL 120 MINUTE WHERE id=:id",Map.of("id",id));
    @SuppressWarnings("unchecked") var items=(List<Map<String,Object>>)orders.list(user,null,null,null,str(orders.detail(user,id),"order_no"),1,20).get("items");
    assertThat(items).hasSize(1);
    assertThat(items.get(0).get("allowedActions")).isEqualTo(orders.detail(user,id).get("allowedActions"));
    assertThat(((List<?>)items.get(0).get("allowedActions")).contains("CANCEL")).isFalse();
    assertThat(((List<?>)orders.detail(owner,id).get("allowedActions")).contains("CHECK_IN")).isFalse();
    cancel(id);
  }
}
