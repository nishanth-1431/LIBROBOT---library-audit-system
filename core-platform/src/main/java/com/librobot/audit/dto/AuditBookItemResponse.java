package com.librobot.audit.dto;

public record AuditBookItemResponse(
        String barcode,
        String title,
        String author,
        String department,
        String status,
        String shelfCode
) {}
