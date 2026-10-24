package com.petlife.shop.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record ShopInputRequest(
    @NotBlank @Size(max = 100) String name,
    @NotBlank @Size(max = 255) String address,
    @NotBlank @Size(max = 20) String contactPhone,
    @Size(max = 2000) String description,
    Long coverAssetId,
    @NotNull @PositiveOrZero Integer expectedVersion) {}
