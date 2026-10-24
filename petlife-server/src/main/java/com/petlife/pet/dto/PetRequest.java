package com.petlife.pet.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;

public record PetRequest(
    @NotBlank @Size(max = 40) String nickname,
    @NotNull @Pattern(regexp = "CAT|DOG") String species,
    @Size(max = 80) String breed,
    @PastOrPresent LocalDate birthDate,
    @NotNull @Pattern(regexp = "UNKNOWN|MALE|FEMALE") String sex,
    @NotNull @DecimalMin("0.01") @DecimalMax("9999.99") @Digits(integer = 4, fraction = 2)
        BigDecimal weightKg,
    @Size(max = 500) String notes,
    Long avatarAssetId) {}
