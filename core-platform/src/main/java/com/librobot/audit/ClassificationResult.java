package com.librobot.audit;

import java.util.List;

/**
 * Immutable summary of an audit classification pass across the four legacy buckets.
 */
public record ClassificationResult(
        String targetShelf,
        List<CatalogBook> available,
        List<CatalogBook> missing,
        List<CatalogBook> safelyIssued,
        List<MisplacedBookItem> misplaced
) {}
