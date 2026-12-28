package com.librobot.audit;

import com.librobot.audit.dto.ScanEventIngestResponse;
import com.librobot.audit.dto.ScanEventRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal ingestion endpoint receiving scan events from the Python vision service
 * per LIBROBOT_MASTER_PLAN.md Section 6.2.
 * NOTE: Authentication via X-Agent-Key is scheduled for Phase 7.
 */
@RestController
@RequestMapping("/api/v1/internal/scan-events")
@Tag(name = "Internal Scan Events", description = "Idempotent scan-event ingestion from the edge vision service (unauthenticated until Phase 7)")
public class ScanEventController {

    private final AuditService auditService;

    public ScanEventController(AuditService auditService) {
        this.auditService = auditService;
    }

    @PostMapping
    @Operation(summary = "Ingest a scan event", description = "Returns 202 Accepted quickly. Idempotent on eventId; stores every distinct event as audit trail and classifies from distinct session barcodes.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Scan event accepted (new or idempotent duplicate)"),
            @ApiResponse(responseCode = "400", description = "Invalid scan event payload"),
            @ApiResponse(responseCode = "404", description = "Audit session not found"),
            @ApiResponse(responseCode = "409", description = "Audit session is closed")
    })
    public ResponseEntity<ScanEventIngestResponse> ingestScanEvent(@Valid @RequestBody ScanEventRequest request) {
        ScanEventIngestResponse response = auditService.ingestScanEvent(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }
}
