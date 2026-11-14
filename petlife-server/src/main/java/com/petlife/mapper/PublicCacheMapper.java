package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/PublicCacheMapper.xml. */
@Mapper
public interface PublicCacheMapper {
  long findRevision(@Param("p") Map<String, Object> p);

  int advanceRevision(@Param("p") Map<String, Object> p);

  int insertCacheInvalidationTask(@Param("p") Map<String, Object> p);

  List<Map<String, Object>> findPendingTasks(@Param("p") Map<String, Object> p);

  int markDone(@Param("p") Map<String, Object> p);

  int reschedule(@Param("p") Map<String, Object> p);

  int deleteCompletedTasks(@Param("p") Map<String, Object> p);
}
