package com.librobot.audit.dto;

import com.librobot.audit.AuditClassification;

public record ScanEventIngestResponse(
        String eventId,
        String sessionId,
        String barcode,
        AuditClassification classification,
        boolean duplicateEvent,
        boolean newBarcode,
        boolean duplicateBarcode,
        String message
) {}
