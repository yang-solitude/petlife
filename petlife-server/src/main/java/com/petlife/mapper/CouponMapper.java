package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/CouponMapper.xml. */
@Mapper
public interface CouponMapper {
  List<Map<String, Object>> findPublicTemplates(@Param("p") Map<String, Object> p);
  long countPublicTemplates(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findUserCoupons(@Param("p") Map<String, Object> p);
  long countUserCoupons(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findTemplates(@Param("p") Map<String, Object> p);
  long countTemplates(@Param("p") Map<String, Object> p);
  Map<String, Object> findTemplate(@Param("p") Map<String, Object> p);
  Map<String, Object> findCouponWithTemplate(@Param("p") Map<String, Object> p);
  Map<String, Object> lockCouponWithTemplate(@Param("p") Map<String, Object> p);
  java.time.LocalDateTime currentTime(@Param("p") Map<String, Object> p);
  int reserveCoupon(@Param("p") Map<String, Object> p);
  int consumeCoupon(@Param("p") Map<String, Object> p);
  int releaseCoupon(@Param("p") Map<String, Object> p);
  Map<String, Object> findUserCoupon(@Param("p") Map<String, Object> p);
  Map<String, Object> lockUserCoupon(@Param("p") Map<String, Object> p);
  int insertCouponUsageLog(@Param("p") Map<String, Object> p);
  long countClaims(@Param("p") Map<String, Object> p);
  int increaseIssuedCount(@Param("p") Map<String, Object> p);
  int insertUserCoupon(@Param("p") Map<String, Object> p);
  int insertCouponTemplate(@Param("p") Map<String, Object> p);
  int updateTemplate(@Param("p") Map<String, Object> p);
  int updateTemplateStatus(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findExpiredCoupons(@Param("p") Map<String, Object> p);
  Map<String, Object> lockExpiringCoupon(@Param("p") Map<String, Object> p);
  int markExpired(@Param("p") Map<String, Object> p);
}
