package com.petlife.review.impl;

import static com.petlife.infrastructure.RowValues.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import com.petlife.infrastructure.MapperResults;
import com.petlife.mapper.ReviewMapper;
import com.petlife.review.*;
import com.petlife.review.dto.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ReviewServiceImpl implements ReviewService {
  private final ReviewMapper mapper;
  private final Transactions tx;
  private final Access access;
  private final Idempotency idem;
  private final Audit audit;
  private final PublicCache cache;

  public ReviewServiceImpl(
      ReviewMapper mapper,
      Transactions tx,
      Access access,
      Idempotency idem,
      Audit audit,
      PublicCache cache) {
    this.mapper = mapper;
    this.tx = tx;
    this.access = access;
    this.idem = idem;
    this.audit = audit;
    this.cache = cache;
  }

  public Map<String, Object> create(Actor actor, long id, String key, ReviewInputRequest r) {
    return tx.run(
        () ->
            idem.execute(
                actor,
                "REVIEW:" + id,
                key,
                r,
                () -> {
                  var o =
                      MapperResults.required(
                          mapper.lockOwnedOrder(args("id", id, "user", actor.id())));
                  access.user(actor);
                  BusinessException.require(
                      "COMPLETED".equals(str(o, "status")), "ORDER_STATE_CONFLICT", "完成服务后才可评价");
                  BusinessException.require(
                      mapper.countOrderReviews(Map.of("id", id)) == 0,
                      "REVIEW_ALREADY_EXISTS",
                      "每单只能评价一次");
                  long reviewId =
                      MapperResults.insert(
                          args(
                              "order_id",
                              id,
                              "user_id",
                              actor.id(),
                              "shop_id",
                              1,
                              "rating",
                              r.rating(),
                              "content",
                              r.content()),
                          mapper::insertReview);
                  cache.invalidateReviews();
                  return args("reviewId", reviewId);
                }));
  }

  @SuppressWarnings("unchecked")
  public Map<String, Object> publicReviews(int page, int size) {
    if (page < 1 || size < 1 || size > 100)
      throw new BusinessException(400, "VALIDATION_ERROR", "分页参数错误");
    // Cache only bounded hot pages; arbitrary/deep pages continue to use database pagination.
    if (page > 20) return loadPublicReviews(page, size);
    return cache.reviews(
        "page:" + page + ":size:" + size, Map.class, () -> loadPublicReviews(page, size));
  }

  private Map<String, Object> loadPublicReviews(int page, int size) {
    return MapperResults.page(
        args(), page, size, mapper::findPublicReviews, mapper::countPublicReviews);
  }

  public Map<String, Object> mine(Actor actor, int page, int size) {
    return MapperResults.page(
        args("u", actor.id()), page, size, mapper::findUserReviews, mapper::countUserReviews);
  }

  public Map<String, Object> all(Actor actor, String visibility, int page, int size) {
    access.merchant(actor);
    return MapperResults.page(
        args("visibility", visibility), page, size, mapper::findReviews, mapper::countReviews);
  }

  public void moderate(Actor actor, long id, ReviewVisibilityRequest r) {
    tx.run(
        () -> {
          access.merchant(actor);
          MapperResults.required(mapper.lockReview(Map.of("id", id)));
          mapper.updateVisibility(
              args(
                  "visibility",
                  r.visibility(),
                  "reason",
                  r.reason(),
                  "actor",
                  actor.id(),
                  "id",
                  id));
          audit.log(actor, "REVIEW_VISIBILITY", "review", id, r.reason());
          cache.invalidateReviews();
          return null;
        });
  }
}
