package com.petlife;
@org.springframework.boot.test.context.TestConfiguration
public class DatabaseTestConfiguration {
  @org.springframework.context.annotation.Bean
  com.petlife.infrastructure.Database fixtureDatabase(javax.sql.DataSource source) { return new com.petlife.infrastructure.Database(source); }
}
