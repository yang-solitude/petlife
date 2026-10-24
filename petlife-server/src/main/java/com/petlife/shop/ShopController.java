package com.petlife.shop;

import com.petlife.catalog.CatalogService;
import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.shop.dto.*;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/merchant/shop")
public class ShopController {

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
    return ApiResponse.ok(catalog.merchantShop(access.current()));
  }

  @PatchMapping
  public ApiResponse<?> patch(@Valid @RequestBody ShopInputRequest p) {
    service.save(access.current(), p);
    return get();
  }

  @PutMapping("/operation-status")
  public ApiResponse<?> operation(@Valid @RequestBody ShopOperationRequest p) {
    service.operation(access.current(), p);
    return get();
  }

  @GetMapping("/business-hours")
  public ApiResponse<?> hours() {
    return get();
  }

  @PutMapping("/business-hours")
  public ApiResponse<?> hours(@Valid @RequestBody ShopHoursRequest p) {
    service.hours(access.current(), p);
    return get();
  }
}
