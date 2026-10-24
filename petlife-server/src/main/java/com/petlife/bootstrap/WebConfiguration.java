package com.petlife.bootstrap;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.module.SimpleModule;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.*;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebConfiguration {
  @Bean
  Jackson2ObjectMapperBuilderCustomizer wireTypes() {
    return builder -> {
      var module = new SimpleModule();
      module.addSerializer(
          Long.class,
          new JsonSerializer<>() {
            public void serialize(Long v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toString());
            }
          });
      module.addSerializer(
          Long.TYPE,
          new JsonSerializer<>() {
            public void serialize(Long v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toString());
            }
          });
      module.addSerializer(
          BigDecimal.class,
          new JsonSerializer<>() {
            public void serialize(BigDecimal v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toPlainString());
            }
          });
      module.addSerializer(
          BigInteger.class,
          new JsonSerializer<>() {
            public void serialize(BigInteger v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toString());
            }
          });
      module.addSerializer(
          LocalDateTime.class,
          new JsonSerializer<>() {
            public void serialize(LocalDateTime v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.atOffset(ZoneOffset.ofHours(8)).toString());
            }
          });
      module.addSerializer(
          Timestamp.class,
          new JsonSerializer<>() {
            public void serialize(Timestamp v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toLocalDateTime().atOffset(ZoneOffset.ofHours(8)).toString());
            }
          });
      module.addSerializer(
          java.sql.Date.class,
          new JsonSerializer<>() {
            public void serialize(java.sql.Date v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toLocalDate().toString());
            }
          });
      module.addSerializer(
          java.sql.Time.class,
          new JsonSerializer<>() {
            public void serialize(java.sql.Time v, JsonGenerator g, SerializerProvider s)
                throws IOException {
              g.writeString(v.toLocalTime().toString());
            }
          });
      builder.modulesToInstall(module);
    };
  }
}
