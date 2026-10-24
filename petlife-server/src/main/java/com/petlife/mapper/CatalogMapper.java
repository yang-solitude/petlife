package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/CatalogMapper.xml. */
@Mapper
public interface CatalogMapper {
  Map<String, Object> findService(@Param("p") Map<String, Object> p);
  Map<String, Object> findShop(@Param("p") Map<String, Object> p);
  Map<String, Object> findPublicShop(@Param("p") Map<String, Object> p);
  Map<String, Object> findShopOperation(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findBusinessHours(@Param("p") Map<String, Object> p);
  Map<String, Object> summarizeReviews(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findCategories(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findPublicCategories(@Param("p") Map<String, Object> p);
  Map<String, Object> lockShopForCategory(@Param("p") Map<String, Object> p);
  int insertServiceCategory(@Param("p") Map<String, Object> p);
  Map<String, Object> lockCategory(@Param("p") Map<String, Object> p);
  int updateCategory(@Param("p") Map<String, Object> p);
  Map<String, Object> lockShopForService(@Param("p") Map<String, Object> p);
  Map<String, Object> findCategory(@Param("p") Map<String, Object> p);
  int insertServiceItem(@Param("p") Map<String, Object> p);
  Map<String, Object> lockService(@Param("p") Map<String, Object> p);
  int updateService(@Param("p") Map<String, Object> p);
  Map<String, Object> findSavedService(@Param("p") Map<String, Object> p);
  Map<String, Object> lockShopForStatus(@Param("p") Map<String, Object> p);
  Map<String, Object> lockServiceForStatus(@Param("p") Map<String, Object> p);
  Map<String, Object> findEnabledCategory(@Param("p") Map<String, Object> p);
  int updateServiceStatus(@Param("p") Map<String, Object> p);
  int softDeleteService(@Param("p") Map<String, Object> p);
  long countCategoryServices(@Param("p") Map<String, Object> p);
  int softDeleteCategory(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findPublicServices(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findMerchantServices(@Param("p") Map<String, Object> p);
  long countMerchantServices(@Param("p") Map<String, Object> p);
}
