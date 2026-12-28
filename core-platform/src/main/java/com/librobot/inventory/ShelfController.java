package com.librobot.inventory;

import com.librobot.inventory.dto.ShelvesResponse;
import com.librobot.inventory.dto.UpdateShelfMapRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller managing tenant department-to-shelf mappings under /api/v1/shelves.
 */
@RestController
@RequestMapping("/api/v1/shelves")
@Tag(name = "Shelves", description = "Department-to-shelf mapping (replaces legacy shelf_map.json)")
public class ShelfController {

    private final ShelfService shelfService;

    public ShelfController(ShelfService shelfService) {
        this.shelfService = shelfService;
    }

    @GetMapping
    @Operation(summary = "Get shelf map and active shelves", description = "Returns the department-to-shelf map, detailed shelf records, and shelf codes currently in use by books.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Shelf map retrieved")
    })
    public ResponseEntity<ShelvesResponse> getShelves() {
        return ResponseEntity.ok(shelfService.getShelves());
    }

    @PutMapping
    @Operation(summary = "Replace department-to-shelf map", description = "Atomically replaces the tenant's department-to-shelf mapping. Duplicate shelf codes return 400 Bad Request.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Shelf map updated"),
            @ApiResponse(responseCode = "400", description = "Invalid or duplicate shelf mapping")
    })
    public ResponseEntity<ShelvesResponse> updateShelfMap(@Valid @RequestBody UpdateShelfMapRequest request) {
        return ResponseEntity.ok(shelfService.updateShelfMap(request));
    }
}
