package com.petlife.infrastructure;

import static com.petlife.infrastructure.Database.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;

@Component
public class PublicCache {
  public static final String SHOP = "petlife:public:shop",
      CATEGORIES = "petlife:public:categories",
      SERVICES = "petlife:public:services";
  private final Database db;
  private final StringRedisTemplate redis;
  private final ObjectMapper json;
  private final boolean enabled;
  private static final Logger log = LoggerFactory.getLogger(PublicCache.class);

  public PublicCache(
      Database db,
      StringRedisTemplate redis,
      ObjectMapper json,
      @Value("${petlife.cache-enabled}") boolean enabled) {
    this.db = db;
    this.redis = redis;
    this.json = json;
    this.enabled = enabled;
  }

  public <T> T get(String key, Class<T> type, Supplier<T> load) {
    if (!enabled) return load.get();
    try {
      String text = redis.opsForValue().get(key);
      if (text != null) return text.equals("null") ? null : json.readValue(text, type);
    } catch (Exception ex) {
      log.warn("Cache read failed; using database, key={}", key);
    }
    T value = load.get();
    try {
      redis
          .opsForValue()
          .set(
              key,
              json.writeValueAsString(value),
              Duration.ofSeconds(
                  value == null
                      ? 30
                      : (key.equals(CATEGORIES) ? 1800 : 300)
                          + ThreadLocalRandom.current().nextInt(61)));
    } catch (Exception ex) {
      log.warn("Cache write failed, key={}", key);
    }
    return value;
  }

  public void invalidate(String key) {
    db.insert("cache_invalidation_task", args("cache_key", key));
    if (enabled && TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            public void afterCommit() {
              try {
                redis.delete(key);
              } catch (Exception ex) {
                log.warn("Cache invalidation deferred, key={}", key);
              }
            }
          });
  }

  public void retry() {
    if (!enabled) return;
    for (var task :
        db.list(
            "SELECT * FROM cache_invalidation_task WHERE status='PENDING' AND"
                + " next_attempt_at<=CURRENT_TIMESTAMP(3) ORDER BY id LIMIT 100",
            Map.of())) {
      try {
        redis.delete(str(task, "cache_key"));
        db.update(
            "UPDATE cache_invalidation_task SET status='DONE',processed_at=CURRENT_TIMESTAMP(3)"
                + " WHERE id=:id",
            Map.of("id", id(task, "id")));
      } catch (Exception ex) {
        db.update(
            "UPDATE cache_invalidation_task SET"
                + " attempts=attempts+1,next_attempt_at=CURRENT_TIMESTAMP(3)+INTERVAL 1"
                + " MINUTE,last_error='Redis unavailable' WHERE id=:id",
            Map.of("id", id(task, "id")));
      }
    }
    db.update(
        "DELETE FROM cache_invalidation_task WHERE status='DONE' AND"
            + " processed_at<CURRENT_TIMESTAMP(3)-INTERVAL 7 DAY",
        Map.of());
  }
}
