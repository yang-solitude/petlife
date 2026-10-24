package com.petlife.bootstrap;

import static com.petlife.infrastructure.Database.*;

import com.petlife.identity.IdentityService;
import com.petlife.infrastructure.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.core.env.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Initialization implements ApplicationRunner {
  private final Database db;
  private final Transactions tx;
  private final PasswordEncoder encoder;
  private final Environment env;

  @Value("${petlife.initialize}")
  boolean initialize;

  @Value("${petlife.demo}")
  boolean demo;

  @Value("${petlife.owner-username}")
  String username;

  @Value("${petlife.owner-password}")
  String ownerPassword;

  @Value("${petlife.demo-user-password}")
  String userPassword;

  public Initialization(Database db, Transactions tx, PasswordEncoder encoder, Environment env) {
    this.db = db;
    this.tx = tx;
    this.encoder = encoder;
    this.env = env;
  }

  public void run(ApplicationArguments arguments) {
    if (initialize)
      tx.run(
          () -> {
            if (db.count("SELECT COUNT(*) FROM shop WHERE id=1", Map.of()) == 0) {
              IdentityService.validPassword(ownerPassword);
              if (!username.matches("[a-z0-9_]{4,32}"))
                throw new IllegalStateException("OWNER_USERNAME invalid");
              long owner =
                  db.insert(
                      "account",
                      args(
                          "username",
                          username,
                          "password_hash",
                          encoder.encode(ownerPassword),
                          "nickname",
                          "店主",
                          "role",
                          "MERCHANT"));
              db.update(
                  "INSERT INTO shop(id,owner_account_id,name,address,contact_phone,description)"
                      + " VALUES(1,:owner,'宠友生活','请填写门店地址','请填写电话','欢迎来到宠友生活')",
                  Map.of("owner", owner));
            }
            return null;
          });
    var shop =
        db.one(
            "SELECT s.*,a.role,a.enabled FROM shop s JOIN account a ON a.id=s.owner_account_id"
                + " WHERE s.id=1",
            Map.of());
    if (!"MERCHANT".equals(str(shop, "role")) || !bool(shop, "enabled"))
      throw new IllegalStateException("Single-shop owner is missing or disabled");
    if (demo) {
      if (!env.acceptsProfiles(Profiles.of("dev", "test")))
        throw new IllegalStateException("Demo data is allowed only in dev/test");
      seedDemo();
    }
  }

  private void seedDemo() {
    IdentityService.validPassword(userPassword);
    tx.run(
        () -> {
          for (String name : List.of("user_a", "user_b")) {
            var old =
                db.optional("SELECT id FROM account WHERE username=:name", Map.of("name", name));
            long user =
                old.isPresent()
                    ? id(old.get(), "id")
                    : db.insert(
                        "account",
                        args(
                            "username",
                            name,
                            "password_hash",
                            encoder.encode(userPassword),
                            "nickname",
                            name,
                            "role",
                            "USER"));
            if (db.count("SELECT COUNT(*) FROM pet_profile WHERE user_id=:u", Map.of("u", user))
                == 0) {
              db.insert(
                  "pet_profile",
                  args(
                      "user_id",
                      user,
                      "nickname",
                      "豆包",
                      "species",
                      "DOG",
                      "breed",
                      "比熊",
                      "birth_date",
                      LocalDate.now().minusYears(2),
                      "sex",
                      "UNKNOWN",
                      "weight_kg",
                      new BigDecimal("5.00")));
              db.insert(
                  "pet_profile",
                  args(
                      "user_id",
                      user,
                      "nickname",
                      "团子",
                      "species",
                      "CAT",
                      "breed",
                      "英短",
                      "sex",
                      "UNKNOWN",
                      "weight_kg",
                      new BigDecimal("4.00")));
            }
          }
          long category =
              db.optional("SELECT id FROM service_category WHERE name='洗护美容'", Map.of())
                  .map(r -> id(r, "id"))
                  .orElseGet(
                      () -> db.insert("service_category", args("name", "洗护美容", "enabled", true)));
          if (db.count("SELECT COUNT(*) FROM service_item", Map.of()) == 0)
            for (int duration : List.of(30, 60, 90))
              for (String species : List.of("CAT", "DOG"))
                db.insert(
                    "service_item",
                    args(
                        "shop_id",
                        1,
                        "category_id",
                        category,
                        "name",
                        species + "洗护" + duration + "分钟",
                        "description",
                        "独立单店演示服务",
                        "price",
                        new BigDecimal(duration * 2),
                        "duration_minutes",
                        duration,
                        "pet_species",
                        species,
                        "min_weight_kg",
                        new BigDecimal("0.10"),
                        "max_weight_kg",
                        new BigDecimal("50.00"),
                        "status",
                        "ON_SALE"));
          if (db.count("SELECT COUNT(*) FROM shop_business_hour", Map.of()) == 0)
            for (int day = 1; day <= 7; day++)
              db.insert(
                  "shop_business_hour",
                  args(
                      "shop_id",
                      1,
                      "weekday",
                      day,
                      "start_time",
                      LocalTime.of(8, 0),
                      "end_time",
                      LocalTime.of(22, 0)));
          var today = db.now().toLocalDate();
          for (int day = 0; day < 14; day++)
            for (int half = 16; half < 44; half++) {
              var start = today.plusDays(day).atStartOfDay().plusMinutes(half * 30L);
              db.update(
                  "INSERT INTO booking_slot(shop_id,start_at,end_at,capacity)"
                      + " VALUES(1,:start,:end,3) ON DUPLICATE KEY UPDATE id=id",
                  args("start", start, "end", start.plusMinutes(30)));
            }
          if (db.count("SELECT COUNT(*) FROM coupon_template", Map.of()) == 0) {
            var now = db.now();
            db.insert(
                "coupon_template",
                args(
                    "name",
                    "满100减20",
                    "threshold_amount",
                    new BigDecimal("100.00"),
                    "face_value",
                    new BigDecimal("20.00"),
                    "total_stock",
                    100,
                    "claim_from",
                    now.minusDays(1),
                    "claim_to",
                    now.plusDays(30),
                    "valid_from",
                    now.minusDays(1),
                    "valid_to",
                    now.plusDays(31),
                    "status",
                    "PUBLISHED"));
          }
          db.update("UPDATE shop SET operation_status='OPEN' WHERE id=1", Map.of());
          return null;
        });
  }
}
