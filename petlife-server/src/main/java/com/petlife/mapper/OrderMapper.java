package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/OrderMapper.xml. */
@Mapper
public interface OrderMapper {
  Map<String, Object> findOwnedPet(@Param("p") Map<String, Object> p);
  Map<String, Object> findShop(@Param("p") Map<String, Object> p);
  Map<String, Object> findServiceWithCategory(@Param("p") Map<String, Object> p);
  java.time.LocalDateTime currentTime(@Param("p") Map<String, Object> p);
  long countOverlappingOrders(@Param("p") Map<String, Object> p);
  int insertServiceOrder(@Param("p") Map<String, Object> p);
  Map<String, Object> findOwnedOrder(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findStatusLog(@Param("p") Map<String, Object> p);
  Map<String, Object> findPaymentSummary(@Param("p") Map<String, Object> p);
  Map<String, Object> findRefundSummary(@Param("p") Map<String, Object> p);
  long countReviews(@Param("p") Map<String, Object> p);
  List<Long> findReviewedOrderIds(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findOrders(@Param("p") Map<String, Object> p);
  long countOrders(@Param("p") Map<String, Object> p);
  Map<String, Object> lockPet(@Param("p") Map<String, Object> p);
  Map<String, Object> findPaymentEvent(@Param("p") Map<String, Object> p);
  int markPaid(@Param("p") Map<String, Object> p);
  int insertPaymentRecord(@Param("p") Map<String, Object> p);
  int insertPaymentEvent(@Param("p") Map<String, Object> p);
  long countPaymentEvents(@Param("p") Map<String, Object> p);
  Map<String, Object> lockEventPet(@Param("p") Map<String, Object> p);
  Map<String, Object> findPaymentResult(@Param("p") Map<String, Object> p);
  Map<String, Object> findPayment(@Param("p") Map<String, Object> p);
  int insertRefundRecord(@Param("p") Map<String, Object> p);
  int markPaymentRefunded(@Param("p") Map<String, Object> p);
  int markCheckedIn(@Param("p") Map<String, Object> p);
  int markCompleted(@Param("p") Map<String, Object> p);
  int markTerminal(@Param("p") Map<String, Object> p);
  Map<String, Object> lockOrderForSettlement(@Param("p") Map<String, Object> p);
  Map<String, Object> lockSettlementPet(@Param("p") Map<String, Object> p);
  int insertOrderStatusLog(@Param("p") Map<String, Object> p);
}
