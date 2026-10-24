package com.petlife.catalog.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record CatalogServiceStatusRequest(
    @NotNull @Pattern(regexp = "ON_SALE|OFF_SALE") String status,
    @NotNull @PositiveOrZero Integer expectedVersion) {}
