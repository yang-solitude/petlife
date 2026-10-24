package com.petlife.identity.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record IdentityRegistrationRequest(
    @NotBlank @Pattern(regexp = "[a-z0-9_]{4,32}") String username,
    @NotBlank String password,
    @NotBlank @Size(max = 40) String nickname) {}
