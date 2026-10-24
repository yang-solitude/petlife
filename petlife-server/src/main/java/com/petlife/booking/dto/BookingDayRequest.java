package com.petlife.booking.dto;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
public record BookingDayRequest(@NotNull LocalDate date, @NotNull Boolean closed, @NotNull @Size(max=200) String reason) {}
