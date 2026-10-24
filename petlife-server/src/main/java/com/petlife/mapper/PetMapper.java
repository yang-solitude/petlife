package com.petlife.mapper;

import com.petlife.entity.PetProfile;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PetMapper {
  List<PetProfile> findByUser(@Param("userId") long userId);
  PetProfile findOwned(@Param("id") long id, @Param("userId") long userId, @Param("lock") boolean lock);
  int insertPet(PetProfile pet);
  int updatePet(PetProfile pet);
  long countActiveOrders(@Param("petId") long petId);
  int softDelete(@Param("id") long id, @Param("userId") long userId);
}
