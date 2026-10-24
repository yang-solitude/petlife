package com.petlife.booking;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import com.petlife.infrastructure.Database;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class BookingController {
  public record Slot(
      @NotNull LocalTime startTime,
      @NotNull @Min(0) @Max(100) Integer capacity,
      @NotNull Boolean enabled) {}

  public record Slots(@NotNull LocalDate date, @NotEmpty @Size(max = 48) List<@Valid Slot> items) {}

  private final BookingService service;
  private final Access access;
  private final Database db;

  public BookingController(BookingService service, Access access, Database db) {
    this.service = service;
    this.access = access;
    this.db = db;
  }

  @GetMapping("/me/booking/availability")
  public ApiResponse<?> availability(
      @RequestParam long serviceId, @RequestParam long petId, @RequestParam LocalDate date) {
    return ApiResponse.ok(service.availability(access.current(), serviceId, petId, date));
  }

  @GetMapping("/merchant/booking-slots")
  public ApiResponse<?> slots(@RequestParam LocalDate date) {
    access.merchant(access.current());
    return ApiResponse.ok(
        service.slots(date.atStartOfDay(), date.plusDays(1).atStartOfDay(), false));
  }

  @PutMapping("/merchant/booking-slots")
  public ApiResponse<?> slots(@Valid @RequestBody Slots p) {
    service.configure(access.current(), p);
    return ApiResponse.ok(Map.of());
  }
}
