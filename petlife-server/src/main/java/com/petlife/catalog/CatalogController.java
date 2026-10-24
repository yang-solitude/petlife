package com.petlife.catalog;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.infrastructure.Database;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {
  public record Category(
      @NotBlank @Size(max = 50) String name,
      @NotNull Integer sortOrder,
      @NotNull Boolean enabled) {}

  public record ServiceInput(
      @NotNull @Positive Long categoryId,
      @NotBlank @Size(max = 100) String name,
      @Size(max = 2000) String description,
      @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal price,
      @NotNull @Min(30) @Max(240) Integer durationMinutes,
      @NotNull @Pattern(regexp = "CAT|DOG") String petSpecies,
      @NotNull @DecimalMin("0.01") @Digits(integer = 4, fraction = 2) BigDecimal minWeightKg,
      @NotNull @DecimalMin("0.01") @Digits(integer = 4, fraction = 2) BigDecimal maxWeightKg,
      Long coverAssetId,
      @PositiveOrZero Integer expectedVersion) {}

  public record ServiceStatus(
      @NotNull @Pattern(regexp = "ON_SALE|OFF_SALE") String status,
      @NotNull @PositiveOrZero Integer expectedVersion) {}

  private final CatalogService service;
  private final Access access;
  private final Database db;

  public CatalogController(CatalogService service, Access access, Database db) {
    this.service = service;
    this.access = access;
    this.db = db;
  }

  @GetMapping("/public/categories")
  public ApiResponse<?> categories() {
    return ApiResponse.ok(service.categories(false));
  }

  @GetMapping("/public/shop")
  public ApiResponse<?> shop() {
    return ApiResponse.ok(service.shop(false));
  }

  @GetMapping("/public/services")
  public ApiResponse<?> services(
      @RequestParam(required = false) Long categoryId,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) BigDecimal minPrice,
      @RequestParam(required = false) BigDecimal maxPrice,
      @RequestParam(required = false) String species,
      @RequestParam(required = false) BigDecimal weightKg,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.ok(
        service.services(
            false, categoryId, keyword, minPrice, maxPrice, species, weightKg, page, size));
  }

  @GetMapping("/merchant/categories")
  public ApiResponse<?> merchantCategories() {
    access.merchant(access.current());
    return ApiResponse.ok(service.categories(true));
  }

  @PostMapping("/merchant/categories")
  public ApiResponse<?> category(@Valid @RequestBody Category p) {
    return ApiResponse.ok(service.category(access.current(), null, p));
  }

  @PutMapping("/merchant/categories/{id}")
  public ApiResponse<?> category(@PathVariable long id, @Valid @RequestBody Category p) {
    return ApiResponse.ok(service.category(access.current(), id, p));
  }

  @GetMapping("/merchant/services")
  public ApiResponse<?> merchantServices(
      @RequestParam(required = false) Long categoryId,
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    access.merchant(access.current());
    return ApiResponse.ok(
        service.services(true, categoryId, keyword, null, null, null, null, page, size));
  }

  @GetMapping("/merchant/services/{id}")
  public ApiResponse<?> get(@PathVariable long id) {
    access.merchant(access.current());
    return ApiResponse.ok(
        db.one("SELECT * FROM service_item WHERE id=:id AND shop_id=1", Map.of("id", id)));
  }

  @PostMapping("/merchant/services")
  public ApiResponse<?> create(@Valid @RequestBody ServiceInput p) {
    return ApiResponse.ok(service.save(access.current(), null, p));
  }

  @PutMapping("/merchant/services/{id}")
  public ApiResponse<?> update(@PathVariable long id, @Valid @RequestBody ServiceInput p) {
    return ApiResponse.ok(service.save(access.current(), id, p));
  }

  @PutMapping("/merchant/services/{id}/status")
  public ApiResponse<?> status(@PathVariable long id, @Valid @RequestBody ServiceStatus p) {
    service.status(access.current(), id, p);
    return ApiResponse.ok(Map.of());
  }
}
