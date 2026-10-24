package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/StatisticsMapper.xml. */
@Mapper
public interface StatisticsMapper {
  java.time.LocalDateTime currentTime(@Param("p") Map<String, Object> p);
  Map<String, Object> summarizePayments(@Param("p") Map<String, Object> p);
  Map<String, Object> summarizeRefunds(@Param("p") Map<String, Object> p);
  long countCreatedOrders(@Param("p") Map<String, Object> p);
  long countCompletedOrders(@Param("p") Map<String, Object> p);
  long countNoShows(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> groupAppointments(@Param("p") Map<String, Object> p);
  Map<String, Object> summarizeReviews(@Param("p") Map<String, Object> p);
  Map<String, Object> summarizeUserPayments(@Param("p") Map<String, Object> p);
  Map<String, Object> summarizeUserRefunds(@Param("p") Map<String, Object> p);
  long countUserCreatedOrders(@Param("p") Map<String, Object> p);
  long countUserCompletedOrders(@Param("p") Map<String, Object> p);
  long countUserCancelledOrders(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> groupUserAppointments(@Param("p") Map<String, Object> p);
  long countCancelledOrders(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> groupServices(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> groupCategories(@Param("p") Map<String, Object> p);
}
