package com.petlife.identity.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record IdentityEnabledRequest(@NotNull Boolean enabled, @NotBlank @Size(max = 500) String reason) {}
