package com.petlife.infrastructure;

import com.petlife.common.BusinessException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;

@Component
public class Transactions {
  private final TransactionTemplate template;

  public Transactions(PlatformTransactionManager manager) {
    template = new TransactionTemplate(manager);
    template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    template.setTimeout(15);
  }

  /** Retry the complete transaction, never an individual capacity write. */
  public <T> T run(Supplier<T> work) {
    for (int attempt = 0; ; attempt++) {
      try {
        return template.execute(status -> work.get());
      } catch (PessimisticLockingFailureException ex) {
        if (attempt == 2)
          throw new BusinessException(503, "TRANSACTION_RETRY_EXHAUSTED", "事务繁忙，请使用原幂等键重试");
        try {
          Thread.sleep(ThreadLocalRandom.current().nextLong(15, 60));
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new BusinessException(503, "DEPENDENCY_UNAVAILABLE", "请求被中断");
        }
      }
    }
  }
}
