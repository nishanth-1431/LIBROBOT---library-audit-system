package com.librobot.inventory.dto;

import java.util.List;
import java.util.Map;

/**
 * Response for GET /api/v1/shelves combining the department-to-shelf map
 * (replacing legacy shelf_map.json) with active shelf codes referenced by books.
 */
public record ShelvesResponse(
        Map<String, String> shelfMap,
        List<String> shelvesInUse,
        List<ShelfResponse> shelves
) {}
