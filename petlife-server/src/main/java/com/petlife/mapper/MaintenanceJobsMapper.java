package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/MaintenanceJobsMapper.xml. */
@Mapper
public interface MaintenanceJobsMapper {
  List<Map<String, Object>> findExpiredOrders(@Param("p") Map<String, Object> p);
  long countCapacityMismatches(@Param("p") Map<String, Object> p);
  long countPaymentMismatches(@Param("p") Map<String, Object> p);
  long countCouponMismatches(@Param("p") Map<String, Object> p);
}
