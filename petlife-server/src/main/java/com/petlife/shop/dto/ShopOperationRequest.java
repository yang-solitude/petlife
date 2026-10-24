package com.petlife.shop.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record ShopOperationRequest(
    @NotNull @Pattern(regexp = "OPEN|PAUSED") String status,
    @NotNull @PositiveOrZero Integer expectedVersion) {}
