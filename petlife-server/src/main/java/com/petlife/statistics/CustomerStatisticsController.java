package com.petlife.statistics;

import com.petlife.common.ApiResponse;
import com.petlife.identity.Access;
import java.time.OffsetDateTime;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/statistics")
public class CustomerStatisticsController {
  private final StatisticsService service;
  private final Access access;

  public CustomerStatisticsController(StatisticsService service, Access access) {
    this.service = service;
    this.access = access;
  }

  @GetMapping("/overview")
  public ApiResponse<?> overview(
      @RequestParam(required = false) OffsetDateTime from,
      @RequestParam(required = false) OffsetDateTime to) {
    return ApiResponse.ok(service.customerOverview(access.current(), from, to));
  }
}
