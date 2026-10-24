package com.petlife.catalog.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;

public record CatalogServiceInputRequest(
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
