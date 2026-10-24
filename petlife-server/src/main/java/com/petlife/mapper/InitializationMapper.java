package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/InitializationMapper.xml. */
@Mapper
public interface InitializationMapper {
  long countShop(@Param("p") Map<String, Object> p);
  int insertAccount(@Param("p") Map<String, Object> p);
  int insertInitialShop(@Param("p") Map<String, Object> p);
  Map<String, Object> findShopOwner(@Param("p") Map<String, Object> p);
  Map<String, Object> findDemoAccount(@Param("p") Map<String, Object> p);
  long countUserPets(@Param("p") Map<String, Object> p);
  int insertPetProfile(@Param("p") Map<String, Object> p);
  Map<String, Object> findDemoCategory(@Param("p") Map<String, Object> p);
  int insertServiceCategory(@Param("p") Map<String, Object> p);
  long countServices(@Param("p") Map<String, Object> p);
  int insertServiceItem(@Param("p") Map<String, Object> p);
  long countBusinessHours(@Param("p") Map<String, Object> p);
  int insertShopBusinessHour(@Param("p") Map<String, Object> p);
  java.time.LocalDateTime currentTime(@Param("p") Map<String, Object> p);
  int insertDemoSlotIfAbsent(@Param("p") Map<String, Object> p);
  long countCouponTemplates(@Param("p") Map<String, Object> p);
  int insertCouponTemplate(@Param("p") Map<String, Object> p);
  int openShop(@Param("p") Map<String, Object> p);
}
