package com.petlife.order.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record OrderCheckInRequest(@NotBlank @Size(max = 128) String verificationCode) {}
