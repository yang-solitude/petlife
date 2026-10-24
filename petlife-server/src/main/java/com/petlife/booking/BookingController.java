package com.petlife.booking;

import com.petlife.booking.dto.*;
import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import jakarta.validation.Valid;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class BookingController {

  private final BookingService service;
  private final Access access;

  public BookingController(BookingService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @GetMapping("/me/booking/availability")
  public ApiResponse<?> availability(
      @RequestParam long serviceId, @RequestParam long petId, @RequestParam LocalDate date) {
    return ApiResponse.ok(service.availability(access.current(), serviceId, petId, date));
  }

  @GetMapping("/merchant/booking-slots")
  public ApiResponse<?> slots(@RequestParam LocalDate date) {
    return ApiResponse.ok(
        service.merchantSlots(access.current(), date));
  }

  @GetMapping("/merchant/booking-day")
  public ApiResponse<?> day(@RequestParam LocalDate date) { return ApiResponse.ok(service.day(access.current(), date)); }

  @PutMapping("/merchant/booking-day")
  public ApiResponse<?> day(@Valid @RequestBody BookingDayRequest r) {
    service.configureDay(access.current(), r); return ApiResponse.ok(service.day(access.current(),r.date()));
  }

  @PutMapping("/merchant/booking-slots")
  public ApiResponse<?> slots(@Valid @RequestBody BookingSlotsRequest p) {
    service.configure(access.current(), p);
    return ApiResponse.ok(Map.of());
  }
}
