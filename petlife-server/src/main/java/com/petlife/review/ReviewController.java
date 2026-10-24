package com.petlife.review;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {
  public record ReviewInput(
      @NotNull @Min(1) @Max(5) Integer rating, @NotBlank @Size(max = 1000) String content) {}

  public record Visibility(
      @NotNull @Pattern(regexp = "VISIBLE|HIDDEN") String visibility,
      @NotBlank @Size(max = 500) String reason) {}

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
      @Valid @RequestBody ReviewInput r) {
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
  public ApiResponse<?> moderate(@PathVariable long id, @Valid @RequestBody Visibility r) {
    service.moderate(access.current(), id, r);
    return ApiResponse.ok(Map.of());
  }
}
