package com.petlife;

import static org.assertj.core.api.Assertions.*;

import com.petlife.chat.ChatTickets;
import com.petlife.common.BusinessException;
import com.petlife.identity.Actor;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ChatTicketsTest {
  @Test
  void ticketIsSingleUseEvenUnderConcurrentHandshakes() throws Exception {
    var tickets = new ChatTickets();
    var actor = new Actor(1, "USER", 0);
    String key = tickets.issue(actor, Instant.now().plusSeconds(60));
    var pool = Executors.newFixedThreadPool(8);
    var successes = new AtomicInteger();
    try {
      var futures = new java.util.ArrayList<Future<?>>();
      for (int i = 0; i < 16; i++)
        futures.add(
            pool.submit(
                () -> {
                  try {
                    assertThat(tickets.consume(key).actor()).isEqualTo(actor);
                    successes.incrementAndGet();
                  } catch (BusinessException expected) {
                    assertThat(expected.status()).isEqualTo(401);
                  }
                }));
      for (var future : futures) future.get(5, TimeUnit.SECONDS);
      assertThat(successes.get()).isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void expiredLoginAndUnknownTicketsAreRejected() {
    var tickets = new ChatTickets();
    assertThatThrownBy(() -> tickets.issue(new Actor(1, "USER", 0), Instant.now().minusSeconds(1)))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> tickets.consume("unknown")).isInstanceOf(BusinessException.class);
  }
}
