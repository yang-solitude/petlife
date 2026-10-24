package com.petlife.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.petlife.entity.Account;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AccountMapper extends BaseMapper<Account> {
  Account findByUsername(@Param("username") String username);
}
