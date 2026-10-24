package com.petlife.order.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;

public record OrderCreateRequest(
    @NotNull @Positive Long petId,
    @NotNull @Positive Long serviceId,
    @NotNull OffsetDateTime startAt,
    @Positive Long userCouponId,
    @NotNull @PositiveOrZero Integer expectedServiceVersion,
    @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2)
        BigDecimal expectedOriginalAmount,
    @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2)
        BigDecimal expectedDiscountAmount,
    @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal expectedPayableAmount,
    @Size(max = 500) String remark) {}
