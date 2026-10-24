package com.petlife.review.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record ReviewInputRequest(
    @NotNull @Min(1) @Max(5) Integer rating, @NotBlank @Size(max = 1000) String content) {}
