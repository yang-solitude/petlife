package com.petlife.shop;

import com.petlife.shop.dto.*;
import com.petlife.identity.Actor;

/** Business contract; implementation lives in impl/ShopServiceImpl. */
public interface ShopService {
  void save(Actor actor, ShopInputRequest p);

  void operation(Actor actor, ShopOperationRequest p);

  void hours(Actor actor, ShopHoursRequest p);
}
