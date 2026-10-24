package com.petlife.pet;

import com.petlife.entity.PetProfile;
import com.petlife.identity.Actor;
import com.petlife.pet.dto.PetRequest;
import com.petlife.pet.vo.PetCreated;
import java.util.List;

public interface PetService {
  List<PetProfile> list(Actor actor);
  PetProfile get(Actor actor, long id);
  PetCreated create(Actor actor, PetRequest request);
  PetProfile update(Actor actor, long id, PetRequest request);
  void delete(Actor actor, long id);
}
