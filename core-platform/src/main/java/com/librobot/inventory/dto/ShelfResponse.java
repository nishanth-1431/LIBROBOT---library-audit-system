package com.librobot.inventory.dto;

import java.time.Instant;

public record ShelfResponse(
        Long id,
        String code,
        String department,
        String label,
        Instant updatedAt
) {}
