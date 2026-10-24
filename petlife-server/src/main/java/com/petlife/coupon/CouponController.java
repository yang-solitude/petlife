package com.petlife.coupon;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.infrastructure.Database;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CouponController {
  public record Template(
      @NotBlank @Size(max = 100) String name,
      @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal thresholdAmount,
      @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal faceValue,
      @NotNull @Min(1) Integer totalStock,
      @NotNull OffsetDateTime claimFrom,
      @NotNull OffsetDateTime claimTo,
      @NotNull OffsetDateTime validFrom,
      @NotNull OffsetDateTime validTo) {}

  private final CouponService service;
  private final Database db;
  private final Access access;

  public CouponController(CouponService service, Database db, Access access) {
    this.service = service;
    this.db = db;
    this.access = access;
  }

  @GetMapping("/public/coupon-templates")
  public ApiResponse<?> publicTemplates(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    String where =
        " FROM coupon_template WHERE status='PUBLISHED' AND claim_from<=CURRENT_TIMESTAMP(3) AND"
            + " claim_to>CURRENT_TIMESTAMP(3)";
    return ApiResponse.ok(
        db.page(
            "SELECT *" + where + " ORDER BY id DESC",
            "SELECT COUNT(*)" + where,
            args(),
            page,
            size));
  }

  @GetMapping("/me/coupons")
  public ApiResponse<?> mine(
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    String effective =
        "CASE WHEN u.status='AVAILABLE' AND t.valid_to<=CURRENT_TIMESTAMP(3) THEN 'EXPIRED' ELSE"
            + " u.status END";
    String where =
        " FROM user_coupon u JOIN coupon_template t ON t.id=u.template_id WHERE u.user_id=:u";
    var p = args("u", access.current().id());
    if (status != null) {
      where += " AND " + effective + "=:status";
      p.put("status", status);
    }
    return ApiResponse.ok(
        db.page(
            "SELECT u.id,u.template_id,"
                + effective
                + " AS status,u.locked_order_id,t.name,t.threshold_amount,t.face_value,t.valid_from,t.valid_to"
                + where
                + " ORDER BY u.id DESC",
            "SELECT COUNT(*)" + where,
            p,
            page,
            size));
  }

  @PostMapping("/me/coupon-templates/{id}/claim")
  public ApiResponse<?> claim(@PathVariable long id, @RequestHeader("Idempotency-Key") String key) {
    return ApiResponse.ok(service.claim(access.current(), id, key));
  }

  @GetMapping("/merchant/coupon-templates")
  public ApiResponse<?> all(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    access.merchant(access.current());
    return ApiResponse.ok(
        db.page(
            "SELECT * FROM coupon_template ORDER BY id DESC",
            "SELECT COUNT(*) FROM coupon_template",
            args(),
            page,
            size));
  }

  @PostMapping("/merchant/coupon-templates")
  public ApiResponse<?> create(@Valid @RequestBody Template p) {
    return ApiResponse.ok(service.save(access.current(), null, p));
  }

  @PutMapping("/merchant/coupon-templates/{id}")
  public ApiResponse<?> update(@PathVariable long id, @Valid @RequestBody Template p) {
    return ApiResponse.ok(service.save(access.current(), id, p));
  }

  @PostMapping("/merchant/coupon-templates/{id}/publish")
  public ApiResponse<?> publish(@PathVariable long id) {
    service.status(access.current(), id, "PUBLISHED");
    return ApiResponse.ok(Map.of());
  }

  @PostMapping("/merchant/coupon-templates/{id}/stop")
  public ApiResponse<?> stop(@PathVariable long id) {
    service.status(access.current(), id, "STOPPED");
    return ApiResponse.ok(Map.of());
  }
}
