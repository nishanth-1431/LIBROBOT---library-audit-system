package com.librobot.inventory.dto;

public record UndoImportResponse(
        String jobId,
        int restoredCount,
        int deletedCount,
        String message
) {}
