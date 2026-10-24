package com.petlife.pet.impl;

import com.petlife.common.BusinessException;
import com.petlife.entity.PetProfile;
import com.petlife.identity.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.infrastructure.storage.AssetService;
import com.petlife.infrastructure.Transactions;
import com.petlife.mapper.PetMapper;
import com.petlife.pet.dto.PetRequest;
import com.petlife.pet.PetService;
import com.petlife.pet.vo.PetCreated;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class PetServiceImpl implements PetService {
  private final PetMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final AssetService assets;
  public PetServiceImpl(PetMapper mapper, Transactions tx, Access access, AssetService assets) {
    this.mapper=mapper; this.tx=tx; this.access=access; this.assets=assets;
  }
  public List<PetProfile> list(Actor actor) {
    access.user(actor);
    return mapper.findByUser(actor.id());
  }
  public PetProfile get(Actor actor, long id) {
    access.user(actor);
    return owned(actor,id,false);
  }
  public PetCreated create(Actor actor, PetRequest request) {
    return tx.run(() -> {
      access.user(actor);
      assets.bind(actor,request.avatarAssetId(),"AVATAR",false);
      var pet=values(actor,request);
      mapper.insertPet(pet);
      return new PetCreated(pet.getId());
    });
  }
  public PetProfile update(Actor actor, long id, PetRequest request) {
    return tx.run(() -> {
      access.user(actor); owned(actor,id,true);
      assets.bind(actor,request.avatarAssetId(),"AVATAR",false);
      var pet=values(actor,request); pet.setId(id); mapper.updatePet(pet);
      return owned(actor,id,false);
    });
  }
  public void delete(Actor actor,long id) {
    tx.run(() -> {
      access.user(actor); owned(actor,id,true);
      BusinessException.require(mapper.countActiveOrders(id)==0,"PET_HAS_ACTIVE_ORDER","宠物还有未结束订单");
      mapper.softDelete(id,actor.id()); return null;
    });
  }
  private PetProfile owned(Actor actor,long id,boolean lock) {
    return MapperResults.required(mapper.findOwned(id,actor.id(),lock));
  }
  private PetProfile values(Actor actor,PetRequest request) {
    var pet=new PetProfile(); pet.setUserId(actor.id());
    pet.setNickname(request.nickname()); pet.setSpecies(request.species()); pet.setBreed(request.breed());
    pet.setBirthDate(request.birthDate()); pet.setSex(request.sex()); pet.setWeightKg(request.weightKg());
    pet.setNotes(Objects.toString(request.notes(),"")); pet.setAvatarAssetId(request.avatarAssetId());
    return pet;
  }
}
