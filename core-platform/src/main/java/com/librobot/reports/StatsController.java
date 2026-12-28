package com.librobot.reports;

import com.librobot.reports.dto.OverviewStatsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller supplying KPIs, distributions, and critical audit flags
 * for the frontend Overview dashboard.
 */
@RestController
@RequestMapping("/api/v1/stats")
@Tag(name = "Stats", description = "Overview dashboard KPIs, distributions, and critical audit flags")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/overview")
    @Operation(summary = "Get overview KPIs and distributions", description = "Returns catalog totals, department/shelf distributions, session counts, and critical flags from the latest audit session.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Overview stats retrieved")
    })
    public ResponseEntity<OverviewStatsResponse> getOverview() {
        return ResponseEntity.ok(statsService.getOverview());
    }
}
