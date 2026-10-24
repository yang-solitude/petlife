package com.petlife.infrastructure;

import static com.petlife.infrastructure.RowValues.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petlife.infrastructure.MapperResults;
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
  public static final String SHOP = "petlife:public:shop",
      CATEGORIES = "petlife:public:categories",
      SERVICES = "petlife:public:services";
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
    MapperResults.insert(args("cache_key", key), mapper::insertCacheInvalidationTask);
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
        mapper.findPendingTasks(Map.of())) {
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
