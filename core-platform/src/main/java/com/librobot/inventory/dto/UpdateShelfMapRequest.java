package com.librobot.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Request body for PUT /api/v1/shelves replacing the tenant's department-to-shelf map.
 */
public record UpdateShelfMapRequest(
        @NotNull(message = "shelfMap is required")
        @NotEmpty(message = "shelfMap must not be empty")
        Map<
                @NotBlank(message = "Department name must not be blank")
                @Size(max = 128, message = "Department name must not exceed 128 characters") String,
                @NotBlank(message = "Shelf code must not be blank")
                @Size(max = 64, message = "Shelf code must not exceed 64 characters") String
        > shelfMap
) {}
