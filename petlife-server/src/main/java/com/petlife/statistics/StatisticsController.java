package com.petlife.statistics;

import com.petlife.common.ApiResponse;
import java.time.OffsetDateTime;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/merchant/statistics")
public class StatisticsController {
  private final StatisticsService service;

  public StatisticsController(StatisticsService service) {
    this.service = service;
  }

  @GetMapping("/overview")
  public ApiResponse<?> overview(
      @RequestParam(required = false) OffsetDateTime from,
      @RequestParam(required = false) OffsetDateTime to) {
    return ApiResponse.ok(service.overview(from, to));
  }

}
