package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/BookingMapper.xml. */
@Mapper
public interface BookingMapper {
  long countCoveringBusinessHours(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findSlots(@Param("p") Map<String, Object> p);
  int increaseReservedCount(@Param("p") Map<String, Object> p);
  int insertOrderSlot(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> lockOrderSlots(@Param("p") Map<String, Object> p);
  int decreaseReservedCount(@Param("p") Map<String, Object> p);
  java.time.LocalDateTime currentTime(@Param("p") Map<String, Object> p);
  Map<String, Object> findOwnedPet(@Param("p") Map<String, Object> p);
  Map<String, Object> findService(@Param("p") Map<String, Object> p);
  Map<String, Object> findShopOperation(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findBusinessHours(@Param("p") Map<String, Object> p);
  Map<String, Object> lockShop(@Param("p") Map<String, Object> p);
  Map<String, Object> lockSlotAtStart(@Param("p") Map<String, Object> p);
  int updateSlot(@Param("p") Map<String, Object> p);
  int insertBookingSlot(@Param("p") Map<String, Object> p);
  Map<String,Object> findDay(@Param("p") Map<String,Object> p);
  int saveDay(@Param("p") Map<String,Object> p);
  List<Map<String,Object>> conflictingOrders(@Param("p") Map<String,Object> p);
}
