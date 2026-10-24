package com.petlife.booking;

import com.petlife.booking.dto.BookingSlotsRequest;
import com.petlife.identity.Actor;
import java.time.*;
import java.util.*;

/** Business contract; implementation lives in impl/BookingServiceImpl. */
public interface BookingService {
  void window(LocalDate date, LocalDateTime now);

  boolean insideHours(LocalDateTime start, LocalDateTime end);

  void eligible(Map<String, Object> pet, Map<String, Object> service);

  void validateTime(LocalDateTime start, LocalDateTime end, LocalDateTime now);

  List<Map<String, Object>> slots(LocalDateTime start, LocalDateTime end, boolean lock);

  boolean available(List<Map<String, Object>> slots, LocalDateTime start, int minutes);

  void occupy(long orderId, List<Map<String, Object>> slots);

  void release(long orderId);

  Map<String, Object> availability(Actor actor, long serviceId, long petId, LocalDate date);

  List<Map<String, Object>> merchantSlots(Actor actor, LocalDate date);

  void configure(Actor actor, BookingSlotsRequest input);
  Map<String,Object> day(Actor actor, LocalDate date);
  void configureDay(Actor actor, com.petlife.booking.dto.BookingDayRequest input);
}
