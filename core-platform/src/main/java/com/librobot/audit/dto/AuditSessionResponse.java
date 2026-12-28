package com.librobot.audit.dto;

import com.librobot.audit.AuditSessionStatus;

import java.time.Instant;

public record AuditSessionResponse(
        String id,
        String targetShelf,
        AuditSessionStatus status,
        String startedBy,
        String cameraSource,
        Instant startedAt,
        Instant endedAt,
        long totalEvents,
        long uniqueBarcodes
) {}
