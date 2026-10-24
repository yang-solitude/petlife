package com.petlife.pet;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.pet.dto.*;
import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/pets")
public class PetController {

  private final PetService service;
  private final Access access;

  public PetController(PetService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @GetMapping
  public ApiResponse<?> list() {
    return ApiResponse.ok(service.list(access.current()));
  }

  @GetMapping("/{id}")
  public ApiResponse<?> get(@PathVariable long id) {
    return ApiResponse.ok(service.get(access.current(), id));
  }

  @PostMapping
  public ApiResponse<?> create(@Valid @RequestBody PetRequest p) {
    return ApiResponse.ok(service.create(access.current(), p));
  }

  @PatchMapping("/{id}")
  public ApiResponse<?> update(@PathVariable long id, @Valid @RequestBody PetRequest p) {
    return ApiResponse.ok(service.update(access.current(), id, p));
  }

  @DeleteMapping("/{id}")
  public ApiResponse<?> delete(@PathVariable long id) {
    service.delete(access.current(), id);
    return ApiResponse.ok(Map.of());
  }
}
