package com.petlife;

import static org.assertj.core.api.Assertions.*;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

/** 校验生产 Mapper 的实际动态 SQL，不将此测试当作真实 MySQL 集成测试。 */
class OrderReviewMapperTest {
  @Test
  void batchQueryBindsIdsAndDoesNotExcludeHiddenReviews() throws Exception {
    var configuration = loadMapper();
    var statement = configuration.getMappedStatement("com.petlife.mapper.OrderMapper.findReviewedOrderIds");
    var bound = statement.getBoundSql(Map.of("p", Map.of("ids", List.of(9L, 3L))));
    assertThat(bound.getSql().replaceAll("\\s+", " ").trim())
        .isEqualTo("SELECT order_id FROM review WHERE order_id IN ( ? , ? )");
    assertThat(bound.getParameterMappings()).hasSize(2);
    assertThat(bound.getAdditionalParameter(bound.getParameterMappings().get(0).getProperty())).isEqualTo(9L);
    assertThat(bound.getAdditionalParameter(bound.getParameterMappings().get(1).getProperty())).isEqualTo(3L);
  }

  @Test
  void emptyBatchCannotReadAllReviews() throws Exception {
    var statement = loadMapper().getMappedStatement("com.petlife.mapper.OrderMapper.findReviewedOrderIds");
    for (var parameters : List.of(Map.of("ids", List.of()), Map.of())) {
      var bound = statement.getBoundSql(Map.of("p", parameters));
      assertThat(bound.getSql().replaceAll("\\s+", " ").trim())
          .isEqualTo("SELECT order_id FROM review WHERE 1=0");
      assertThat(bound.getParameterMappings()).isEmpty();
    }
  }

  private Configuration loadMapper() throws Exception {
    var configuration = new Configuration();
    try (InputStream input = getClass().getResourceAsStream("/mapper/OrderMapper.xml")) {
      assertThat(input).isNotNull();
      new XMLMapperBuilder(input, configuration, "mapper/OrderMapper.xml", configuration.getSqlFragments()).parse();
    }
    return configuration;
  }
}
