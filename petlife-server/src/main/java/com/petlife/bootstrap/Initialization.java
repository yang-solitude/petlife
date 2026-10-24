package com.petlife.bootstrap;

import static com.petlife.infrastructure.RowValues.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.RowValues;
import com.petlife.mapper.InitializationMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.core.env.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Initialization implements ApplicationRunner {
  private final InitializationMapper mapper;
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

  public Initialization(InitializationMapper mapper, Transactions tx, PasswordEncoder encoder, Environment env) {
    this.mapper = mapper;
    this.tx = tx;
    this.encoder = encoder;
    this.env = env;
  }

  public void run(ApplicationArguments arguments) {
    if (initialize)
      tx.run(
          () -> {
            if (mapper.countShop(Map.of()) == 0) {
              com.petlife.identity.PasswordPolicy.validate(ownerPassword);
              if (!username.matches("[a-z0-9_]{4,32}"))
                throw new IllegalStateException("OWNER_USERNAME invalid");
              long owner =
                  MapperResults.insert(args(
                          "username",
                          username,
                          "password_hash",
                          encoder.encode(ownerPassword),
                          "nickname",
                          "店主",
                          "role",
                          "MERCHANT"), mapper::insertAccount);
              mapper.insertInitialShop(Map.of("owner", owner));
            }
            return null;
          });
    var shop =
        Optional.ofNullable(mapper.findShopOwner(Map.of())).orElseThrow(() -> new IllegalStateException("门店尚未初始化：首次运行请设置 petlife.initialize=true 和 petlife.owner-password，成功后关闭初始化开关"));
    if (!"MERCHANT".equals(str(shop, "role")) || !bool(shop, "enabled"))
      throw new IllegalStateException("Single-shop owner is missing or disabled");
    if (demo) {
      if (!env.acceptsProfiles(Profiles.of("dev", "test")))
        throw new IllegalStateException("Demo data is allowed only in dev/test");
      seedDemo();
    }
  }

  private void seedDemo() {
    com.petlife.identity.PasswordPolicy.validate(userPassword);
    tx.run(
        () -> {
          for (String name : List.of("user_a", "user_b")) {
            var old =
                Optional.ofNullable(mapper.findDemoAccount(Map.of("name", name)));
            long user =
                old.isPresent()
                    ? id(old.get(), "id")
                    : MapperResults.insert(args(
                            "username",
                            name,
                            "password_hash",
                            encoder.encode(userPassword),
                            "nickname",
                            name,
                            "role",
                            "USER"), mapper::insertAccount);
            if (mapper.countUserPets(Map.of("u", user))
                == 0) {
              MapperResults.insert(args(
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
                      new BigDecimal("5.00")), mapper::insertPetProfile);
              MapperResults.insert(args(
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
                      new BigDecimal("4.00")), mapper::insertPetProfile);
            }
          }
          long category =
              Optional.ofNullable(mapper.findDemoCategory(Map.of()))
                  .map(r -> id(r, "id"))
                  .orElseGet(
                      () -> MapperResults.insert(args("name", "洗护美容", "enabled", true), mapper::insertServiceCategory));
          if (mapper.countServices(Map.of()) == 0)
            for (int duration : List.of(30, 60, 90))
              for (String species : List.of("CAT", "DOG"))
                MapperResults.insert(args(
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
                        "ON_SALE"), mapper::insertServiceItem);
          if (mapper.countBusinessHours(Map.of()) == 0)
            for (int day = 1; day <= 7; day++)
              MapperResults.insert(args(
                      "shop_id",
                      1,
                      "weekday",
                      day,
                      "start_time",
                      LocalTime.of(8, 0),
                      "end_time",
                      LocalTime.of(22, 0)), mapper::insertShopBusinessHour);
          var today = mapper.currentTime(RowValues.args()).toLocalDate();
          for (int day = 0; day < 14; day++)
            for (int half = 16; half < 44; half++) {
              var start = today.plusDays(day).atStartOfDay().plusMinutes(half * 30L);
              mapper.insertDemoSlotIfAbsent(args("start", start, "end", start.plusMinutes(30)));
            }
          if (mapper.countCouponTemplates(Map.of()) == 0) {
            var now = mapper.currentTime(RowValues.args());
            MapperResults.insert(args(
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
                    "PUBLISHED"), mapper::insertCouponTemplate);
          }
          mapper.openShop(Map.of());
          return null;
        });
  }
}
