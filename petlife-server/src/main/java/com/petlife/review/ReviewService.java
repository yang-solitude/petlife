package com.petlife.review;

import static com.petlife.infrastructure.Database.*;

import com.petlife.common.BusinessException;
import com.petlife.identity.*;
import com.petlife.infrastructure.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ReviewService {
  private final Database db;
  private final Transactions tx;
  private final Access access;
  private final Idempotency idem;
  private final Audit audit;

  public ReviewService(Database db, Transactions tx, Access access, Idempotency idem, Audit audit) {
    this.db = db;
    this.tx = tx;
    this.access = access;
    this.idem = idem;
    this.audit = audit;
  }

  public Map<String, Object> create(
      Actor actor, long id, String key, ReviewController.ReviewInput r) {
    return tx.run(
        () ->
            idem.execute(
                actor,
                "REVIEW:" + id,
                key,
                r,
                () -> {
                  var o =
                      db.one(
                          "SELECT status FROM service_order WHERE id=:id AND user_id=:user FOR"
                              + " UPDATE",
                          args("id", id, "user", actor.id()));
                  access.user(actor);
                  BusinessException.require(
                      "COMPLETED".equals(str(o, "status")), "ORDER_STATE_CONFLICT", "完成服务后才可评价");
                  BusinessException.require(
                      db.count("SELECT COUNT(*) FROM review WHERE order_id=:id", Map.of("id", id))
                          == 0,
                      "REVIEW_ALREADY_EXISTS",
                      "每单只能评价一次");
                  return args(
                      "reviewId",
                      db.insert(
                          "review",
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
                              r.content())));
                }));
  }

  public Map<String, Object> publicReviews(int page, int size) {
    return db.page(
        "SELECT r.id,r.rating,r.content,r.created_at,CONCAT(LEFT(a.nickname,1),'***') AS author"
            + " FROM review r JOIN account a ON a.id=r.user_id WHERE r.shop_id=1 AND"
            + " r.visibility='VISIBLE' ORDER BY r.created_at DESC,r.id DESC",
        "SELECT COUNT(*) FROM review WHERE shop_id=1 AND visibility='VISIBLE'",
        args(),
        page,
        size);
  }

  public Map<String, Object> mine(Actor actor, int page, int size) {
    return db.page(
        "SELECT * FROM review WHERE user_id=:u ORDER BY id DESC",
        "SELECT COUNT(*) FROM review WHERE user_id=:u",
        args("u", actor.id()),
        page,
        size);
  }

  public Map<String, Object> all(Actor actor, String visibility, int page, int size) {
    access.merchant(actor);
    String where = " FROM review WHERE shop_id=1";
    var p = args();
    if (visibility != null) {
      where += " AND visibility=:visibility";
      p.put("visibility", visibility);
    }
    return db.page(
        "SELECT *" + where + " ORDER BY id DESC", "SELECT COUNT(*)" + where, p, page, size);
  }

  public void moderate(Actor actor, long id, ReviewController.Visibility r) {
    tx.run(
        () -> {
          access.merchant(actor);
          db.one("SELECT id FROM review WHERE id=:id AND shop_id=1 FOR UPDATE", Map.of("id", id));
          db.update(
              "UPDATE review SET"
                  + " visibility=:visibility,moderation_reason=:reason,moderated_by=:actor,moderated_at=CURRENT_TIMESTAMP(3)"
                  + " WHERE id=:id AND shop_id=1",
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
          return null;
        });
  }
}
