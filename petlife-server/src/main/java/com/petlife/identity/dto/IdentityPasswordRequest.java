package com.petlife.identity.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record IdentityPasswordRequest(@NotBlank String oldPassword, @NotBlank String newPassword) {}
