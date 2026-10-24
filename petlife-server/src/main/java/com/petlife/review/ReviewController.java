package com.petlife.review;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.review.dto.*;
import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {

  private final ReviewService service;
  private final Access access;

  public ReviewController(ReviewService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @PostMapping("/me/orders/{id}/review")
  public ApiResponse<?> create(
      @PathVariable long id,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody ReviewInputRequest r) {
    return ApiResponse.ok(service.create(access.current(), id, key, r));
  }

  @GetMapping("/public/reviews")
  public ApiResponse<?> publicReviews(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.publicReviews(page, size));
  }

  @GetMapping("/me/reviews")
  public ApiResponse<?> mine(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.mine(access.current(), page, size));
  }

  @GetMapping("/merchant/reviews")
  public ApiResponse<?> all(
      @RequestParam(required = false) String visibility,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(service.all(access.current(), visibility, page, size));
  }

  @PutMapping("/merchant/reviews/{id}/visibility")
  public ApiResponse<?> moderate(@PathVariable long id, @Valid @RequestBody ReviewVisibilityRequest r) {
    service.moderate(access.current(), id, r);
    return ApiResponse.ok(Map.of());
  }
}
