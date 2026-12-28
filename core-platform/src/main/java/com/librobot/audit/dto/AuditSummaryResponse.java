package com.librobot.audit.dto;

import com.librobot.audit.AuditSessionStatus;

import java.util.List;

public record AuditSummaryResponse(
        String sessionId,
        String targetShelf,
        AuditSessionStatus status,
        int availableCount,
        int missingCount,
        int safelyIssuedCount,
        int misplacedCount,
        long totalEvents,
        long uniqueBarcodes,
        List<AuditBookItemResponse> available,
        List<AuditBookItemResponse> missing,
        List<AuditBookItemResponse> safelyIssued,
        List<MisplacedBookResponse> misplaced
) {}
