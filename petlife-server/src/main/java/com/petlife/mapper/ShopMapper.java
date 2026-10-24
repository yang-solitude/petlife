package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/ShopMapper.xml. */
@Mapper
public interface ShopMapper {
  Map<String, Object> lockShop(@Param("p") Map<String, Object> p);
  int updateShop(@Param("p") Map<String, Object> p);
  int updateOperationStatus(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findActiveAppointments(@Param("p") Map<String, Object> p);
  int deleteBusinessHours(@Param("p") Map<String, Object> p);
  int insertShopBusinessHour(@Param("p") Map<String, Object> p);
  int incrementVersion(@Param("p") Map<String, Object> p);
}
