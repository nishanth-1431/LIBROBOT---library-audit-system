package com.librobot.audit.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Inbound scan event contract sent by the Python vision service
 * to POST /api/v1/internal/scan-events (docs/scan-event.schema.json).
 */
public record ScanEventRequest(
        @NotBlank(message = "eventId is required")
        @Size(max = 36, message = "eventId must not exceed 36 characters")
        String eventId,

        @NotBlank(message = "sessionId is required")
        @Size(max = 36, message = "sessionId must not exceed 36 characters")
        String sessionId,

        @NotBlank(message = "barcode is required")
        @Size(max = 64, message = "barcode must not exceed 64 characters")
        String barcode,

        @Size(max = 32, message = "symbology must not exceed 32 characters")
        String symbology,

        @DecimalMin(value = "0.0", message = "confidence must be >= 0.0")
        @DecimalMax(value = "1.0", message = "confidence must be <= 1.0")
        Double confidence,

        Instant capturedAt,

        @Size(max = 64, message = "source must not exceed 64 characters")
        String source,

        String ocr,

        String colorHint
) {}
