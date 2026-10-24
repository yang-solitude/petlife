package com.petlife.pet;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.storage.AssetService;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class PetService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final AssetService assets;

  public PetService(Database db, Transactions tx, Access access, AssetService assets) {
    this.db = db;
    this.tx = tx;
    this.access = access;
    this.assets = assets;
  }

  public List<Map<String, Object>> list(Actor actor) {
    return db.list(
        "SELECT * FROM pet_profile WHERE user_id=:u AND deleted_at IS NULL ORDER BY id",
        Map.of("u", actor.id()));
  }

  public Map<String, Object> get(Actor actor, long id) {
    return owned(actor, id, false);
  }

  public Map<String, Object> create(Actor actor, PetController.Pet p) {
    return tx.run(
        () -> {
          access.user(actor);
          assets.bind(actor, p.avatarAssetId(), "AVATAR", false);
          return args("petId", db.insert("pet_profile", values(actor, p)));
        });
  }

  public Map<String, Object> update(Actor actor, long id, PetController.Pet p) {
    return tx.run(
        () -> {
          access.user(actor);
          owned(actor, id, true);
          assets.bind(actor, p.avatarAssetId(), "AVATAR", false);
          var values = values(actor, p);
          values.put("id", id);
          db.update(
              "UPDATE pet_profile SET"
                  + " nickname=:nickname,species=:species,breed=:breed,birth_date=:birth_date,sex=:sex,weight_kg=:weight_kg,notes=:notes,avatar_asset_id=:avatar_asset_id"
                  + " WHERE id=:id AND user_id=:user_id",
              values);
          return owned(actor, id, false);
        });
  }

  public void delete(Actor actor, long id) {
    tx.run(
        () -> {
          access.user(actor);
          owned(actor, id, true);
          BusinessException.require(
              db.count(
                      "SELECT COUNT(*) FROM service_order WHERE pet_id=:id AND status IN"
                          + " ('PENDING_PAYMENT','PENDING_SERVICE','IN_SERVICE')",
                      Map.of("id", id))
                  == 0,
              "PET_HAS_ACTIVE_ORDER",
              "宠物还有未结束订单");
          db.update(
              "UPDATE pet_profile SET deleted_at=CURRENT_TIMESTAMP(3) WHERE id=:id AND user_id=:u",
              args("id", id, "u", actor.id()));
          return null;
        });
  }

  private Map<String, Object> owned(Actor actor, long id, boolean lock) {
    return db.one(
        "SELECT * FROM pet_profile WHERE id=:id AND user_id=:u AND deleted_at IS NULL"
            + (lock ? " FOR UPDATE" : ""),
        args("id", id, "u", actor.id()));
  }

  private Map<String, Object> values(Actor a, PetController.Pet p) {
    return args(
        "user_id",
        a.id(),
        "nickname",
        p.nickname(),
        "species",
        p.species(),
        "breed",
        p.breed(),
        "birth_date",
        p.birthDate(),
        "sex",
        p.sex(),
        "weight_kg",
        p.weightKg(),
        "notes",
        Objects.toString(p.notes(), ""),
        "avatar_asset_id",
        p.avatarAssetId());
  }
}
