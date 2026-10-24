package com.petlife.pet;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/pets")
public class PetController {
  public record Pet(
      @NotBlank @Size(max = 40) String nickname,
      @NotNull @Pattern(regexp = "CAT|DOG") String species,
      @Size(max = 80) String breed,
      @PastOrPresent LocalDate birthDate,
      @NotNull @Pattern(regexp = "UNKNOWN|MALE|FEMALE") String sex,
      @NotNull @DecimalMin("0.01") @DecimalMax("9999.99") @Digits(integer = 4, fraction = 2)
          BigDecimal weightKg,
      @Size(max = 500) String notes,
      Long avatarAssetId) {}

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
  public ApiResponse<?> create(@Valid @RequestBody Pet p) {
    return ApiResponse.ok(service.create(access.current(), p));
  }

  @PatchMapping("/{id}")
  public ApiResponse<?> update(@PathVariable long id, @Valid @RequestBody Pet p) {
    return ApiResponse.ok(service.update(access.current(), id, p));
  }

  @DeleteMapping("/{id}")
  public ApiResponse<?> delete(@PathVariable long id) {
    service.delete(access.current(), id);
    return ApiResponse.ok(Map.of());
  }
}
