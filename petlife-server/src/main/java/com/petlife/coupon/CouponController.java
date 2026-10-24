package com.petlife.coupon;

import com.petlife.common.ApiResponse;
import com.petlife.coupon.dto.*;
import com.petlife.identity.Access;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CouponController {

  private final CouponService service;
  private final Access access;

  public CouponController(CouponService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @GetMapping("/public/coupon-templates")
  public ApiResponse<?> publicTemplates(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.publicTemplates(page, size));
  }

  @GetMapping("/me/coupons")
  public ApiResponse<?> mine(
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.mine(access.current(), status, page, size));
  }

  @PostMapping("/me/coupon-templates/{id}/claim")
  public ApiResponse<?> claim(@PathVariable long id, @RequestHeader("Idempotency-Key") String key) {
    return ApiResponse.ok(service.claim(access.current(), id, key));
  }

  @GetMapping("/merchant/coupon-templates")
  public ApiResponse<?> all(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.all(access.current(), page, size));
  }

  @PostMapping("/merchant/coupon-templates")
  public ApiResponse<?> create(@Valid @RequestBody CouponTemplateRequest p) {
    return ApiResponse.ok(service.save(access.current(), null, p));
  }

  @PutMapping("/merchant/coupon-templates/{id}")
  public ApiResponse<?> update(@PathVariable long id, @Valid @RequestBody CouponTemplateRequest p) {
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
