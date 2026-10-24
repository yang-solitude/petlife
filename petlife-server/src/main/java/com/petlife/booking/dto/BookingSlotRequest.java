package com.petlife.booking.dto;

import jakarta.validation.constraints.*;
import java.time.*;

public record BookingSlotRequest(
    @NotNull LocalTime startTime,
    @NotNull @Min(0) @Max(100) Integer capacity,
    @NotNull Boolean enabled) {}
