package com.petlife.catalog;

import com.petlife.catalog.dto.*;
import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {

  private final CatalogService service;
  private final Access access;

  public CatalogController(CatalogService service, Access access) {
    this.service = service;
    this.access = access;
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

  @GetMapping("/public/services/{id}")
  public ApiResponse<?> publicDetail(@PathVariable long id) {
    return ApiResponse.ok(service.publicDetail(id));
  }

  @GetMapping("/merchant/categories")
  public ApiResponse<?> merchantCategories() {
    return ApiResponse.ok(service.merchantCategories(access.current()));
  }

  @PostMapping("/merchant/categories")
  public ApiResponse<?> category(@Valid @RequestBody CatalogCategoryRequest p) {
    return ApiResponse.ok(service.category(access.current(), null, p));
  }

  @PutMapping("/merchant/categories/{id}")
  public ApiResponse<?> category(
      @PathVariable long id, @Valid @RequestBody CatalogCategoryRequest p) {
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
        service.merchantServices(access.current(), categoryId, keyword, page, size));
  }

  @GetMapping("/merchant/services/{id}")
  public ApiResponse<?> get(@PathVariable long id) {
    return ApiResponse.ok(service.detail(access.current(), id));
  }

  @PostMapping("/merchant/services")
  public ApiResponse<?> create(@Valid @RequestBody CatalogServiceInputRequest p) {
    return ApiResponse.ok(service.save(access.current(), null, p));
  }

  @PutMapping("/merchant/services/{id}")
  public ApiResponse<?> update(
      @PathVariable long id, @Valid @RequestBody CatalogServiceInputRequest p) {
    return ApiResponse.ok(service.save(access.current(), id, p));
  }

  @PutMapping("/merchant/services/{id}/status")
  public ApiResponse<?> status(
      @PathVariable long id, @Valid @RequestBody CatalogServiceStatusRequest p) {
    service.status(access.current(), id, p);
    return ApiResponse.ok(Map.of());
  }

  @DeleteMapping("/merchant/services/{id}")
  public ApiResponse<?> delete(@PathVariable long id, @RequestParam int expectedVersion) {
    service.delete(access.current(), id, expectedVersion);
    return ApiResponse.ok(Map.of());
  }

  @DeleteMapping("/merchant/categories/{id}")
  public ApiResponse<?> deleteCategory(@PathVariable long id) {
    service.deleteCategory(access.current(), id);
    return ApiResponse.ok(Map.of());
  }
}
