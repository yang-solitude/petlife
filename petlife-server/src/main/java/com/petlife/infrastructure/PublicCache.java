package com.petlife.infrastructure;

import static com.petlife.infrastructure.RowValues.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petlife.mapper.PublicCacheMapper;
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
  public static final String SHOP = "petlife:public:shop:v2",
      CATEGORIES = "petlife:public:categories",
      SERVICES = "petlife:public:services",
      REVIEWS = "petlife:public:reviews";
  private final PublicCacheMapper mapper;
  private final StringRedisTemplate redis;
  private final ObjectMapper json;
  private final boolean enabled;
  private static final Logger log = LoggerFactory.getLogger(PublicCache.class);

  public PublicCache(
      PublicCacheMapper mapper,
      StringRedisTemplate redis,
      ObjectMapper json,
      @Value("${petlife.cache-enabled}") boolean enabled) {
    this.mapper = mapper;
    this.redis = redis;
    this.json = json;
    this.enabled = enabled;
  }

  public <T> T get(String key, Class<T> type, Supplier<T> load) {
    return get(key, type, 300, 60, load);
  }

  private <T> T get(String key, Class<T> type, int ttl, int jitter, Supplier<T> load) {
    // Never publish an uncommitted query result to a shared cache.
    if (!enabled || TransactionSynchronizationManager.isActualTransactionActive())
      return load.get();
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
                      : (key.equals(CATEGORIES) ? 1800 : ttl)
                          + ThreadLocalRandom.current().nextInt(jitter + 1)));
    } catch (Exception ex) {
      log.warn("Cache write failed, key={}", key);
    }
    return value;
  }

  /** A committed DB revision fences off late cache fills from a previous review version. */
  public <T> T reviews(String suffix, Class<T> type, Supplier<T> load) {
    if (!enabled || TransactionSynchronizationManager.isActualTransactionActive())
      return load.get();
    long revision = mapper.findRevision(Map.of("key", REVIEWS));
    return get(REVIEWS + ":v" + revision + ":" + suffix, type, 120, 30, load);
  }

  public void invalidateReviews() {
    if (!TransactionSynchronizationManager.isActualTransactionActive())
      throw new IllegalStateException("Review revision must change in the business transaction");
    if (mapper.advanceRevision(Map.of("key", REVIEWS)) != 1)
      throw new IllegalStateException("Missing public review cache revision");
  }

  public void invalidate(String key) {
    if (!TransactionSynchronizationManager.isActualTransactionActive())
      throw new IllegalStateException(
          "Cache invalidation must be recorded in the business transaction");
    MapperResults.insert(args("cache_key", key), mapper::insertCacheInvalidationTask);
    if (enabled && TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            public void afterCommit() {
              try {
                redis.delete(key);
                // The scheduled retry marks completion and deletes again as a safety net.
              } catch (Exception ex) {
                log.warn("Cache invalidation deferred, key={}", key);
              }
            }
          });
  }

  public void retry() {
    if (!enabled) return;
    for (var task : mapper.findPendingTasks(Map.of())) {
      try {
        redis.delete(str(task, "cache_key"));
        mapper.markDone(Map.of("id", id(task, "id")));
      } catch (Exception ex) {
        mapper.reschedule(Map.of("id", id(task, "id")));
      }
    }
    mapper.deleteCompletedTasks(Map.of());
  }
}
