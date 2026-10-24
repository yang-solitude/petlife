package com.petlife.coupon.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;

public record CouponTemplateRequest(
    @NotBlank @Size(max = 100) String name,
    @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal thresholdAmount,
    @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal faceValue,
    @NotNull @Min(1) Integer totalStock,
    @NotNull OffsetDateTime claimFrom,
    @NotNull OffsetDateTime claimTo,
    @NotNull OffsetDateTime validFrom,
    @NotNull OffsetDateTime validTo) {}
