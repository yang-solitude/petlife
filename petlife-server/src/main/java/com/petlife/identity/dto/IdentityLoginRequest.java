package com.petlife.identity.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record IdentityLoginRequest(
    @NotBlank @Size(max = 32) String username, @NotBlank @Size(max = 64) String password) {}
