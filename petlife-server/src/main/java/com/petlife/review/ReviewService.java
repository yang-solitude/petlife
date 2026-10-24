package com.petlife.review;

import com.petlife.review.dto.*;
import com.petlife.identity.Actor;
import java.util.Map;

/** Business contract; implementation lives in impl/ReviewServiceImpl. */
public interface ReviewService {
  Map<String, Object> create(
      Actor actor, long id, String key, ReviewInputRequest r);

  Map<String, Object> publicReviews(int page, int size);

  Map<String, Object> mine(Actor actor, int page, int size);

  Map<String, Object> all(Actor actor, String visibility, int page, int size);

  void moderate(Actor actor, long id, ReviewVisibilityRequest r);
}
