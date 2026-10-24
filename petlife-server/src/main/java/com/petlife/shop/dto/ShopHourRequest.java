package com.petlife.shop.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record ShopHourRequest(
    @NotNull @Min(1) @Max(7) Integer weekday,
    @NotNull LocalTime startTime,
    @NotNull LocalTime endTime) {}
