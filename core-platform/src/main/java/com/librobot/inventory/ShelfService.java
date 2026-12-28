package com.librobot.inventory;

import com.librobot.common.TenantContext;
import com.librobot.inventory.dto.ShelfResponse;
import com.librobot.inventory.dto.ShelvesResponse;
import com.librobot.inventory.dto.UpdateShelfMapRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Manages tenant-scoped department-to-shelf mappings (replaces legacy shelf_map.json).
 */
@Service
public class ShelfService {

    private final ShelfRepository shelfRepository;
    private final BookRepository bookRepository;

    public ShelfService(ShelfRepository shelfRepository, BookRepository bookRepository) {
        this.shelfRepository = shelfRepository;
        this.bookRepository = bookRepository;
    }

    @Transactional(readOnly = true)
    public ShelvesResponse getShelves() {
        String tenantId = TenantContext.getTenantId();
        List<Shelf> shelves = shelfRepository.findAllByTenantId(tenantId).stream()
                .sorted(Comparator.comparing(Shelf::getDepartment, String.CASE_INSENSITIVE_ORDER))
                .toList();

        Map<String, String> shelfMap = new LinkedHashMap<>();
        List<ShelfResponse> shelfResponses = new ArrayList<>();
        for (Shelf shelf : shelves) {
            shelfMap.put(shelf.getDepartment(), shelf.getCode());
            shelfResponses.add(toResponse(shelf));
        }

        List<String> shelvesInUse = bookRepository.findDistinctShelfCodesByTenantId(tenantId);
        return new ShelvesResponse(shelfMap, shelvesInUse, shelfResponses);
    }

    /**
     * Atomically replaces the tenant's department-to-shelf mapping.
     * Enforces unique shelf codes per tenant matching uk_shelves_tenant_code in V2.
     */
    @Transactional
    public ShelvesResponse updateShelfMap(UpdateShelfMapRequest request) {
        String tenantId = TenantContext.getTenantId();

        Map<String, String> cleanedMap = new LinkedHashMap<>();
        Set<String> seenCodes = new LinkedHashSet<>();

        for (Map.Entry<String, String> entry : request.shelfMap().entrySet()) {
            String department = entry.getKey() != null ? entry.getKey().trim() : "";
            String code = entry.getValue() != null ? entry.getValue().trim() : "";

            if (department.isEmpty()) {
                throw new IllegalArgumentException("Department name must not be blank");
            }
            if (code.isEmpty()) {
                throw new IllegalArgumentException("Shelf code for department '" + department + "' must not be blank");
            }
            if (!seenCodes.add(code)) {
                throw new IllegalArgumentException("Shelf code '" + code + "' cannot be assigned to multiple departments");
            }
            cleanedMap.put(department, code);
        }

        // Load existing shelves for this tenant indexed by code
        List<Shelf> existingShelves = shelfRepository.findAllByTenantId(tenantId);
        Map<String, Shelf> existingByCode = new HashMap<>();
        for (Shelf shelf : existingShelves) {
            existingByCode.put(shelf.getCode(), shelf);
        }

        // Delete shelves whose codes are no longer present in the new map
        List<Shelf> toRemove = existingShelves.stream()
                .filter(s -> !seenCodes.contains(s.getCode()))
                .toList();
        if (!toRemove.isEmpty()) {
            shelfRepository.deleteAll(toRemove);
            shelfRepository.flush();
        }

        // Upsert remaining / new shelves
        Instant now = Instant.now();
        for (Map.Entry<String, String> entry : cleanedMap.entrySet()) {
            String department = entry.getKey();
            String code = entry.getValue();

            Shelf shelf = existingByCode.get(code);
            if (shelf != null) {
                shelf.setDepartment(department);
                shelf.setLabel(department + " Shelf");
                shelf.setUpdatedAt(now);
                shelfRepository.save(shelf);
            } else {
                shelfRepository.save(new Shelf(tenantId, code, department, department + " Shelf"));
            }
        }

        return getShelves();
    }

    private static ShelfResponse toResponse(Shelf shelf) {
        return new ShelfResponse(
                shelf.getId(),
                shelf.getCode(),
                shelf.getDepartment(),
                shelf.getLabel(),
                shelf.getUpdatedAt()
        );
    }
}
