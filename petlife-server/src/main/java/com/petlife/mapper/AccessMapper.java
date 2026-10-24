package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/AccessMapper.xml. */
@Mapper
public interface AccessMapper {
  Map<String, Object> lockAccount(@Param("p") Map<String, Object> p);
  long countOwnedShops(@Param("p") Map<String, Object> p);
}
