package com.petlife.order;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.order.dto.*;
import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.time.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class OrderController {

  private final OrderService service;
  private final Access access;

  public OrderController(OrderService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @PostMapping("/me/order-quotes")
  public ApiResponse<?> quote(@Valid @RequestBody OrderQuoteRequest r) {
    return ApiResponse.ok(service.quote(access.current(), r));
  }

  @PostMapping("/me/orders")
  public ApiResponse<?> create(
      @Valid @RequestBody OrderCreateRequest r, @RequestHeader("Idempotency-Key") String key) {
    return ApiResponse.ok(service.create(access.current(), r, key));
  }

  @GetMapping("/me/order-requests/{key}")
  public ApiResponse<?> creationResult(@PathVariable String key) {
    return ApiResponse.ok(service.creationResult(access.current(), key));
  }

  @GetMapping({"/me/orders", "/merchant/orders"})
  public ApiResponse<?> list(
      @RequestParam(required = false) String status,
      @RequestParam(required = false) LocalDate dateFrom,
      @RequestParam(required = false) LocalDate dateTo,
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.list(access.current(), status, dateFrom, dateTo, keyword, page, size));
  }

  @GetMapping({"/me/orders/{id}", "/merchant/orders/{id}"})
  public ApiResponse<?> detail(@PathVariable long id) {
    return ApiResponse.ok(service.detail(access.current(), id));
  }

  @PostMapping("/me/orders/{id}/mock-payment")
  public ApiResponse<?> pay(@PathVariable long id, @RequestHeader("Idempotency-Key") String key) {
    return ApiResponse.ok(service.action(access.current(), id, "PAY", key, ""));
  }

  @PostMapping({"/me/orders/{id}/cancel", "/merchant/orders/{id}/cancel"})
  public ApiResponse<?> cancel(
      @PathVariable long id,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody OrderReasonRequest reason) {
    return ApiResponse.ok(service.action(access.current(), id, "CANCEL", key, reason.reason()));
  }

  @PostMapping("/merchant/orders/{id}/check-in")
  public ApiResponse<?> checkIn(
      @PathVariable long id,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody OrderCheckInRequest r) {
    return ApiResponse.ok(
        service.action(access.current(), id, "CHECK_IN", key, r.verificationCode()));
  }

  @PostMapping("/merchant/orders/{id}/complete")
  public ApiResponse<?> complete(
      @PathVariable long id, @RequestHeader("Idempotency-Key") String key) {
    return ApiResponse.ok(service.action(access.current(), id, "COMPLETE", key, ""));
  }

  @PostMapping("/merchant/orders/{id}/no-show")
  public ApiResponse<?> noShow(
      @PathVariable long id, @RequestHeader("Idempotency-Key") String key) {
    return ApiResponse.ok(service.action(access.current(), id, "NO_SHOW", key, ""));
  }
}
