package com.librobot.audit.dto;

import jakarta.validation.constraints.Size;

public record CreateAuditSessionRequest(
        @Size(max = 64, message = "Target shelf must not exceed 64 characters")
        String targetShelf,

        @Size(max = 255, message = "Started by must not exceed 255 characters")
        String startedBy,

        @Size(max = 64, message = "Camera source must not exceed 64 characters")
        String cameraSource
) {}
