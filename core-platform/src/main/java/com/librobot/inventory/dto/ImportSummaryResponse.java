package com.librobot.inventory.dto;

import com.librobot.inventory.ImportJobStatus;

public record ImportSummaryResponse(
        String jobId,
        String fileName,
        ImportJobStatus status,
        int totalProcessed,
        int rowsOk,
        int rowsFailed,
        String message
) {}
