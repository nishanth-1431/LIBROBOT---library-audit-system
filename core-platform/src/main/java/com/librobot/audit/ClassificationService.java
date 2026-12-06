package com.librobot.audit;

import java.util.*;

/**
 * Pure domain classification engine ported from legacy/backend/app.py build_status()
 * and ADR 0003 decisions D1-D4. Intentionally free of Spring, JPA, and database dependencies.
 */
public class ClassificationService {

    private static final String DEFAULT_SHELF = "A1";

    /**
     * Recomputes the full audit classification lists from the catalog, fixed session
     * target shelf (nullable for whole-library mode), and scanned barcodes.
     */
    public ClassificationResult classify(
            List<CatalogBook> catalogBooks,
            String targetShelf,
            Collection<String> scannedBarcodes
    ) {
        String normalizedTarget = normalizeTargetShelf(targetShelf);
        Set<String> uniqueScanned = deduplicateScanned(scannedBarcodes);
        Map<String, CatalogBook> catalogByBarcode = indexCatalog(catalogBooks);

        List<CatalogBook> available = new ArrayList<>();
        List<CatalogBook> missing = new ArrayList<>();
        List<CatalogBook> safelyIssued = new ArrayList<>();
        List<MisplacedBookItem> misplaced = new ArrayList<>();

        for (CatalogBook book : catalogByBarcode.values()) {
            boolean isScanned = uniqueScanned.contains(book.barcode().trim());
            String bookShelf = resolveBookShelf(book.shelfCode());
            boolean isIssued = isIssuedStatus(book.status());

            if (isScanned) {
                if (normalizedTarget != null && !bookShelf.equals(normalizedTarget)) {
                    misplaced.add(new MisplacedBookItem(
                            book.barcode(),
                            book.title(),
                            book.author(),
                            book.department(),
                            bookShelf,
                            normalizedTarget
                    ));
                } else {
                    available.add(book);
                }
            } else {
                if (normalizedTarget == null || bookShelf.equals(normalizedTarget)) {
                    if (isIssued) {
                        safelyIssued.add(book);
                    } else {
                        missing.add(book);
                    }
                }
            }
        }

        // D2: Uncataloged barcodes appear in summary/report misplaced list as "Unknown Book"
        for (String scannedBarcode : uniqueScanned) {
            if (!catalogByBarcode.containsKey(scannedBarcode)) {
                misplaced.add(new MisplacedBookItem(
                        scannedBarcode,
                        "Unknown Book",
                        "Unknown",
                        "Unknown",
                        "Unknown",
                        normalizedTarget != null ? normalizedTarget : "Unknown"
                ));
            }
        }

        return new ClassificationResult(
                normalizedTarget,
                List.copyOf(available),
                List.copyOf(missing),
                List.copyOf(safelyIssued),
                List.copyOf(misplaced)
        );
    }

    /**
     * Classifies a single incoming scan event (for ScanEvent persistence in D2).
     * Returns UNKNOWN when the barcode is absent from the catalog.
     */
    public AuditClassification classifyScanEvent(
            List<CatalogBook> catalogBooks,
            String targetShelf,
            String scannedBarcode
    ) {
        if (scannedBarcode == null || scannedBarcode.trim().isEmpty()) {
            return AuditClassification.UNKNOWN;
        }
        String cleanBarcode = scannedBarcode.trim();
        Map<String, CatalogBook> catalogByBarcode = indexCatalog(catalogBooks);
        CatalogBook book = catalogByBarcode.get(cleanBarcode);

        if (book == null) {
            return AuditClassification.UNKNOWN;
        }

        String normalizedTarget = normalizeTargetShelf(targetShelf);
        String bookShelf = resolveBookShelf(book.shelfCode());
        if (normalizedTarget != null && !bookShelf.equals(normalizedTarget)) {
            return AuditClassification.MISPLACED;
        }
        return AuditClassification.AVAILABLE;
    }

    private static String normalizeTargetShelf(String targetShelf) {
        if (targetShelf == null) {
            return null;
        }
        String trimmed = targetShelf.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Set<String> deduplicateScanned(Collection<String> scannedBarcodes) {
        Set<String> deduplicated = new LinkedHashSet<>();
        if (scannedBarcodes == null) {
            return deduplicated;
        }
        for (String barcode : scannedBarcodes) {
            if (barcode != null && !barcode.trim().isEmpty()) {
                deduplicated.add(barcode.trim());
            }
        }
        return deduplicated;
    }

    private static Map<String, CatalogBook> indexCatalog(List<CatalogBook> catalogBooks) {
        Map<String, CatalogBook> map = new LinkedHashMap<>();
        if (catalogBooks == null) {
            return map;
        }
        for (CatalogBook book : catalogBooks) {
            if (book != null && book.barcode() != null && !book.barcode().trim().isEmpty()) {
                map.put(book.barcode().trim(), book);
            }
        }
        return map;
    }

    private static String resolveBookShelf(String shelfCode) {
        if (shelfCode == null || shelfCode.trim().isEmpty()) {
            return DEFAULT_SHELF;
        }
        return shelfCode.trim();
    }

    private static boolean isIssuedStatus(String status) {
        return status != null && "issued".equalsIgnoreCase(status.trim());
    }
}
