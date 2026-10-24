package com.petlife.statistics;

import java.time.OffsetDateTime;
import java.util.Map;

/** Business contract; implementation lives in impl/StatisticsServiceImpl. */
public interface StatisticsService {
  Map<String, Object> overview(OffsetDateTime from, OffsetDateTime to);
  Map<String, Object> customerOverview(com.petlife.identity.Actor actor, OffsetDateTime from, OffsetDateTime to);
}
