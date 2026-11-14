package com.petlife.catalog;

import com.petlife.catalog.dto.*;
import com.petlife.identity.Actor;
import java.math.BigDecimal;
import java.util.Map;

/** Business contract; implementation lives in impl/CatalogServiceImpl. */
public interface CatalogService {
  Map<String, Object> merchantShop(Actor actor);

  Object merchantCategories(Actor actor);

  Object merchantServices(Actor actor, Long categoryId, String keyword, int page, int size);

  Map<String, Object> detail(Actor actor, long id);

  Map<String, Object> publicDetail(long id);

  Map<String, Object> shop(boolean merchant);

  Object categories(boolean merchant);

  Map<String, Object> category(Actor actor, Long id, CatalogCategoryRequest r);

  Map<String, Object> save(Actor actor, Long id, CatalogServiceInputRequest r);

  void status(Actor actor, long id, CatalogServiceStatusRequest r);

  void delete(Actor actor, long id, int expectedVersion);

  void deleteCategory(Actor actor, long id);

  Object services(
      boolean merchant,
      Long categoryId,
      String keyword,
      BigDecimal min,
      BigDecimal max,
      String species,
      BigDecimal weight,
      int page,
      int size);
}
