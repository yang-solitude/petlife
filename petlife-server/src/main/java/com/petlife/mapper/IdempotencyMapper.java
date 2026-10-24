package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/IdempotencyMapper.xml. */
@Mapper
public interface IdempotencyMapper {
  int claimRequest(@Param("p") Map<String, Object> p);
  Map<String, Object> lockRequest(@Param("p") Map<String, Object> p);
  Map<String, Object> findRequest(@Param("p") Map<String, Object> p);
  int saveResult(@Param("p") Map<String, Object> p);
}
