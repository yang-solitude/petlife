package com.petlife.order.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record OrderReasonRequest(@NotBlank @Size(max = 500) String reason) {}
