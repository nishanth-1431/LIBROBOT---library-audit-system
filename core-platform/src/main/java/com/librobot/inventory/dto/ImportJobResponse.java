package com.librobot.inventory.dto;

import com.librobot.inventory.ImportJobStatus;

import java.time.Instant;

public record ImportJobResponse(
        String id,
        String fileName,
        ImportJobStatus status,
        int rowsOk,
        int rowsFailed,
        String backupRef,
        Instant createdAt
) {}
