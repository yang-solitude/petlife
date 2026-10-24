package com.petlife.identity.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record IdentityProfileRequest(
    @NotBlank @Size(max = 40) String nickname,
    @Size(max = 20) String phone,
    Long avatarAssetId) {}
