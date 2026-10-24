package com.petlife.order.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record OrderQuoteRequest(
    @NotNull @Positive Long petId,
    @NotNull @Positive Long serviceId,
    @NotNull OffsetDateTime startAt,
    @Positive Long userCouponId) {}
