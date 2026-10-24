package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/AuditMapper.xml. */
@Mapper
public interface AuditMapper {
  int insertAuditLog(@Param("p") Map<String, Object> p);
}
