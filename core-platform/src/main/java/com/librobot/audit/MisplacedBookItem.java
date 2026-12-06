package com.librobot.audit;

/**
 * Represents a misplaced or uncataloged book found during an audit session,
 * preserving both its registered shelf (or "Unknown") and the shelf it was found on.
 */
public record MisplacedBookItem(
        String barcode,
        String title,
        String author,
        String department,
        String registeredShelf,
        String foundOnShelf
) {}
