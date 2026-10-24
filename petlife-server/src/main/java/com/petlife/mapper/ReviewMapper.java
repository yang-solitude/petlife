package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/ReviewMapper.xml. */
@Mapper
public interface ReviewMapper {
  Map<String, Object> lockOwnedOrder(@Param("p") Map<String, Object> p);
  long countOrderReviews(@Param("p") Map<String, Object> p);
  int insertReview(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findPublicReviews(@Param("p") Map<String, Object> p);
  long countPublicReviews(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findUserReviews(@Param("p") Map<String, Object> p);
  long countUserReviews(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findReviews(@Param("p") Map<String, Object> p);
  long countReviews(@Param("p") Map<String, Object> p);
  Map<String, Object> lockReview(@Param("p") Map<String, Object> p);
  int updateVisibility(@Param("p") Map<String, Object> p);
}
