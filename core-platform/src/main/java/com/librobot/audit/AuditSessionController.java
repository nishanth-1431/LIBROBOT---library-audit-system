package com.librobot.audit;

import com.librobot.audit.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST controller managing audit session lifecycle and classified audit views
 * under /api/v1/audit-sessions.
 */
@RestController
@RequestMapping("/api/v1/audit-sessions")
@Tag(name = "Audit Sessions", description = "Create, inspect, reset, close, and query library audit sessions")
public class AuditSessionController {

    private final AuditService auditService;

    public AuditSessionController(AuditService auditService) {
        this.auditService = auditService;
    }

    @PostMapping
    @Operation(summary = "Create an audit session", description = "Fixes targetShelf at creation (null/blank means whole-library audit per ADR 0003 D4).")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Audit session created"),
            @ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<AuditSessionResponse> createSession(
            @Valid @RequestBody(required = false) CreateAuditSessionRequest request
    ) {
        AuditSessionResponse created = auditService.createSession(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get audit session details")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Session found"),
            @ApiResponse(responseCode = "404", description = "Session not found")
    })
    public ResponseEntity<AuditSessionResponse> getSession(@PathVariable String id) {
        return ResponseEntity.ok(auditService.getSession(id));
    }

    @PostMapping("/{id}/reset")
    @Operation(summary = "Reset an active audit session", description = "Deletes all scan events for this session while keeping its fixed targetShelf.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Session reset"),
            @ApiResponse(responseCode = "404", description = "Session not found"),
            @ApiResponse(responseCode = "409", description = "Session is closed")
    })
    public ResponseEntity<AuditSessionResponse> resetSession(@PathVariable String id) {
        return ResponseEntity.ok(auditService.resetSession(id));
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close an audit session", description = "Marks the session CLOSED so future scan events are rejected.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Session closed"),
            @ApiResponse(responseCode = "404", description = "Session not found")
    })
    public ResponseEntity<AuditSessionResponse> closeSession(@PathVariable String id) {
        return ResponseEntity.ok(auditService.closeSession(id));
    }

    @GetMapping("/{id}/summary")
    @Operation(summary = "Get full audit summary", description = "Dynamically recomputes available, missing, safely_issued, and misplaced (including unknown barcodes per D2).")
    public ResponseEntity<AuditSummaryResponse> getSummary(@PathVariable String id) {
        return ResponseEntity.ok(auditService.getSummary(id));
    }

    @GetMapping("/{id}/found")
    @Operation(summary = "List found (available) books in this session")
    public ResponseEntity<List<AuditBookItemResponse>> getFound(@PathVariable String id) {
        return ResponseEntity.ok(auditService.getFound(id));
    }

    @GetMapping("/{id}/missing")
    @Operation(summary = "List missing books in this session")
    public ResponseEntity<List<AuditBookItemResponse>> getMissing(@PathVariable String id) {
        return ResponseEntity.ok(auditService.getMissing(id));
    }

    @GetMapping("/{id}/misplaced")
    @Operation(summary = "List misplaced books (including unknown barcodes per D2)")
    public ResponseEntity<List<MisplacedBookResponse>> getMisplaced(@PathVariable String id) {
        return ResponseEntity.ok(auditService.getMisplaced(id));
    }
}
