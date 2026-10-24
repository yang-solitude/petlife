package com.petlife.review.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record ReviewVisibilityRequest(
    @NotNull @Pattern(regexp = "VISIBLE|HIDDEN") String visibility,
    @NotBlank @Size(max = 500) String reason) {}
