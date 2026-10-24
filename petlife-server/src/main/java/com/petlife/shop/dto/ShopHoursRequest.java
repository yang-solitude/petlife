package com.petlife.shop.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.time.*;
import java.util.List;

public record ShopHoursRequest(
    @NotNull @Size(max = 21) List<@Valid ShopHourRequest> items,
    @NotNull @PositiveOrZero Integer expectedVersion) {}
