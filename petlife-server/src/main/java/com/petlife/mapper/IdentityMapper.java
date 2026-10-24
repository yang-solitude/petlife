package com.petlife.mapper;

import com.petlife.identity.vo.AccountProfile;
import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL is defined in mapper/IdentityMapper.xml. */
@Mapper
public interface IdentityMapper {
  AccountProfile findProfile(@Param("p") Map<String, Object> p);
  int updateProfile(@Param("p") Map<String, Object> p);
  Map<String, Object> lockAccount(@Param("p") Map<String, Object> p);
  int incrementTokenVersion(@Param("p") Map<String, Object> p);
  Map<String, Object> lockAccountForPasswordChange(@Param("p") Map<String, Object> p);
  int updatePassword(@Param("p") Map<String, Object> p);
  List<Map<String, Object>> findCustomers(@Param("p") Map<String, Object> p);
  long countCustomers(@Param("p") Map<String, Object> p);
  Map<String, Object> lockCustomer(@Param("p") Map<String, Object> p);
  int updateCustomerEnabled(@Param("p") Map<String, Object> p);
}
