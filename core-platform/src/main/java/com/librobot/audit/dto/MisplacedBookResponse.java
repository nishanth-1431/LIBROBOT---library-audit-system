package com.librobot.audit.dto;

public record MisplacedBookResponse(
        String barcode,
        String title,
        String author,
        String department,
        String registeredShelf,
        String foundOnShelf
) {}
