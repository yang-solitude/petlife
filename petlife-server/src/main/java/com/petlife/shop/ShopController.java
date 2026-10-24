package com.petlife.shop;

import com.petlife.catalog.CatalogService;
import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalTime;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/merchant/shop")
public class ShopController {
  public record ShopInput(
      @NotBlank @Size(max = 100) String name,
      @NotBlank @Size(max = 255) String address,
      @NotBlank @Size(max = 20) String contactPhone,
      @Size(max = 2000) String description,
      Long coverAssetId,
      @NotNull @PositiveOrZero Integer expectedVersion) {}

  public record Operation(
      @NotNull @Pattern(regexp = "OPEN|PAUSED") String status,
      @NotNull @PositiveOrZero Integer expectedVersion) {}

  public record Hour(
      @NotNull @Min(1) @Max(7) Integer weekday,
      @NotNull LocalTime startTime,
      @NotNull LocalTime endTime) {}

  public record Hours(
      @NotNull @Size(max = 21) List<@Valid Hour> items,
      @NotNull @PositiveOrZero Integer expectedVersion) {}

  private final ShopService service;
  private final CatalogService catalog;
  private final Access access;

  public ShopController(ShopService service, CatalogService catalog, Access access) {
    this.service = service;
    this.catalog = catalog;
    this.access = access;
  }

  @GetMapping
  public ApiResponse<?> get() {
    access.merchant(access.current());
    return ApiResponse.ok(catalog.shop(true));
  }

  @PatchMapping
  public ApiResponse<?> patch(@Valid @RequestBody ShopInput p) {
    service.save(access.current(), p);
    return get();
  }

  @PutMapping("/operation-status")
  public ApiResponse<?> operation(@Valid @RequestBody Operation p) {
    service.operation(access.current(), p);
    return get();
  }

  @GetMapping("/business-hours")
  public ApiResponse<?> hours() {
    return get();
  }

  @PutMapping("/business-hours")
  public ApiResponse<?> hours(@Valid @RequestBody Hours p) {
    service.hours(access.current(), p);
    return get();
  }
}
