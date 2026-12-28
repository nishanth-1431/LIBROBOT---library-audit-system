package com.librobot.reports.dto;

import com.librobot.audit.AuditSessionStatus;

import java.util.List;

public record OverviewStatsResponse(
        long totalBooks,
        long availableBooks,
        long issuedBooks,
        long totalShelves,
        long activeSessions,
        long closedSessions,
        long totalScanEvents,
        List<DistributionItem> departmentDistribution,
        List<DistributionItem> shelfDistribution,
        CriticalFlags criticalFlags
) {
    public record DistributionItem(String label, long count) {}

    public record CriticalFlags(
            String latestSessionId,
            AuditSessionStatus latestSessionStatus,
            int missingCount,
            int misplacedCount,
            int unknownBarcodeCount
    ) {}
}
