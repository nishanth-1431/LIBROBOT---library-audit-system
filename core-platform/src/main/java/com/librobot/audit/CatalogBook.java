package com.librobot.audit;

/**
 * Pure domain representation of a cataloged book for framework-free classification.
 */
public record CatalogBook(
        String barcode,
        String title,
        String author,
        String department,
        String status,
        String shelfCode
) {}
