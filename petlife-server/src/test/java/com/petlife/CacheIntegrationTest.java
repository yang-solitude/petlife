package com.petlife;

import static com.petlife.infrastructure.Database.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.petlife.infrastructure.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(
    properties = {
      "petlife.initialize=true",
      "petlife.demo=true",
      "petlife.owner-password=IntegrationOwner123!",
      "petlife.demo-user-password=IntegrationUser123!",
      "petlife.jwt-secret=integration-only-random-secret-32-bytes-long",
      "petlife.verification-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "petlife.jobs-enabled=false",
      "petlife.cache-enabled=true"
    })
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(DatabaseTestConfiguration.class)
@org.springframework.test.context.ContextConfiguration(initializers = IsolatedTestDatabase.class)
@EnabledIfEnvironmentVariable(named = "PETLIFE_INTEGRATION", matches = "true")
class CacheIntegrationTest {
  @Autowired PublicCache cache;
  @Autowired Transactions tx;
  @Autowired Database db;
  @MockitoBean StringRedisTemplate redis;

  @Test
  void outageFallsBackAndPersistedInvalidationRetries() {
    when(redis.opsForValue())
        .thenThrow(
            new org.springframework.data.redis.RedisConnectionFailureException("test outage"));
    AtomicInteger loads = new AtomicInteger();
    String key = "petlife:test:" + UUID.randomUUID();
    Map result =
        cache.get(
            key,
            Map.class,
            () -> {
              loads.incrementAndGet();
              return Map.of("name", "database");
            });
    assertThat(result).containsEntry("name", "database");
    assertThat(loads.get()).isOne();
    when(redis.delete(key))
        .thenThrow(
            new org.springframework.data.redis.RedisConnectionFailureException("test outage"));
    tx.run(
        () -> {
          cache.invalidate(key);
          return null;
        });
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM cache_invalidation_task WHERE cache_key=:key AND"
                    + " status='PENDING'",
                Map.of("key", key)))
        .isOne();
    cache.retry();
    assertThat(
            db.count(
                "SELECT attempts FROM cache_invalidation_task WHERE cache_key=:key",
                Map.of("key", key)))
        .isOne();
    doReturn(true).when(redis).delete(key);
    db.update(
        "UPDATE cache_invalidation_task SET next_attempt_at=CURRENT_TIMESTAMP(3) WHERE"
            + " cache_key=:key",
        Map.of("key", key));
    cache.retry();
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM cache_invalidation_task WHERE cache_key=:key AND"
                    + " status='DONE'",
                Map.of("key", key)))
        .isOne();
    verify(redis, atLeast(2)).delete(key);
  }

  @Test
  void cacheHitAndNullValueDoNotLoadDatabase() {
    ValueOperations<String, String> values = mock(ValueOperations.class);
    when(redis.opsForValue()).thenReturn(values);
    when(values.get("petlife:hit")).thenReturn("{\"name\":\"cached\"}");
    when(values.get("petlife:null")).thenReturn("null");
    assertThat(
            cache.get(
                "petlife:hit",
                Map.class,
                () -> {
                  throw new AssertionError("Unexpected database read");
                }))
        .containsEntry("name", "cached");
    assertThat(
            cache.get(
                "petlife:null",
                Map.class,
                () -> {
                  throw new AssertionError("Unexpected database read");
                }))
        .isNull();
  }

  @Test
  void committedRollbackLeavesNoInvalidationTask() {
    String key = "petlife:rollback:" + UUID.randomUUID();
    assertThatThrownBy(
            () ->
                tx.run(
                    () -> {
                      cache.invalidate(key);
                      throw new IllegalStateException("injected");
                    }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(
            db.count(
                "SELECT COUNT(*) FROM cache_invalidation_task WHERE cache_key=:key",
                Map.of("key", key)))
        .isZero();
    verify(redis, never()).delete(key);
  }
}
