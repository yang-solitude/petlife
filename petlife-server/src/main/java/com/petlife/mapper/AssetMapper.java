package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/AssetMapper.xml. */
@Mapper
public interface AssetMapper {
  int insertFileAsset(@Param("p") Map<String, Object> p);
  Map<String, Object> lockOwnedAsset(@Param("p") Map<String, Object> p);
  int bindAsset(@Param("p") Map<String, Object> p);
  Map<String, Object> findAccessibleAsset(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findUnboundAssets(@Param("p") Map<String, Object> p);
  Map<String, Object> lockUnboundAsset(@Param("p") Map<String, Object> p);
  int deleteAsset(@Param("p") Map<String, Object> p);
}
