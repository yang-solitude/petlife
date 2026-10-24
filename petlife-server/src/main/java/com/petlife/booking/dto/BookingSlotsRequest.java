package com.petlife.booking.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.time.*;
import java.util.List;

public record BookingSlotsRequest(@NotNull LocalDate date, @NotEmpty @Size(max = 48) List<@Valid BookingSlotRequest> items) {}
