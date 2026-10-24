package com.petlife;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Refuse an unsafe database before Flyway or demo initialization can execute. */
public class IsolatedTestDatabase
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {
  @Override
  public void initialize(ConfigurableApplicationContext context) {
    String url = context.getEnvironment().getProperty("spring.datasource.url", "");
    if (!url.matches("jdbc:mysql://[^/]+/petlife_test(?:\\?.*)?")) {
      throw new IllegalStateException(
          "Integration tests require the isolated petlife_test database");
    }
  }
}
