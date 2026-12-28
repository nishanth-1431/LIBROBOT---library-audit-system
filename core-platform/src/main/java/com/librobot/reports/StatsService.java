package com.librobot.reports;

import com.librobot.audit.AuditService;
import com.librobot.audit.AuditSession;
import com.librobot.audit.AuditSessionRepository;
import com.librobot.audit.AuditSessionStatus;
import com.librobot.audit.ScanEventRepository;
import com.librobot.audit.dto.AuditSummaryResponse;
import com.librobot.common.TenantContext;
import com.librobot.inventory.BookRepository;
import com.librobot.inventory.BookStatus;
import com.librobot.inventory.ShelfRepository;
import com.librobot.reports.dto.OverviewStatsResponse;
import com.librobot.reports.dto.OverviewStatsResponse.CriticalFlags;
import com.librobot.reports.dto.OverviewStatsResponse.DistributionItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Aggregates tenant-scoped KPIs, department/shelf distributions, and critical flags
 * from the most recent audit session for the Overview page.
 */
@Service
public class StatsService {

    private final BookRepository bookRepository;
    private final ShelfRepository shelfRepository;
    private final AuditSessionRepository auditSessionRepository;
    private final ScanEventRepository scanEventRepository;
    private final AuditService auditService;

    public StatsService(
            BookRepository bookRepository,
            ShelfRepository shelfRepository,
            AuditSessionRepository auditSessionRepository,
            ScanEventRepository scanEventRepository,
            AuditService auditService
    ) {
        this.bookRepository = bookRepository;
        this.shelfRepository = shelfRepository;
        this.auditSessionRepository = auditSessionRepository;
        this.scanEventRepository = scanEventRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public OverviewStatsResponse getOverview() {
        String tenantId = TenantContext.getTenantId();

        long totalBooks = bookRepository.countByTenantId(tenantId);
        long availableBooks = bookRepository.countByTenantIdAndStatus(tenantId, BookStatus.AVAILABLE);
        long issuedBooks = bookRepository.countByTenantIdAndStatus(tenantId, BookStatus.ISSUED);
        long totalShelves = shelfRepository.countByTenantId(tenantId);
        long activeSessions = auditSessionRepository.countByTenantIdAndStatus(tenantId, AuditSessionStatus.ACTIVE);
        long closedSessions = auditSessionRepository.countByTenantIdAndStatus(tenantId, AuditSessionStatus.CLOSED);
        long totalScanEvents = scanEventRepository.countByTenantId(tenantId);

        List<DistributionItem> departmentDistribution = bookRepository.countByDepartmentForTenant(tenantId).stream()
                .map(row -> new DistributionItem(String.valueOf(row[0]), ((Number) row[1]).longValue()))
                .toList();

        List<DistributionItem> shelfDistribution = bookRepository.countByShelfForTenant(tenantId).stream()
                .map(row -> new DistributionItem(String.valueOf(row[0]), ((Number) row[1]).longValue()))
                .toList();

        CriticalFlags criticalFlags = buildCriticalFlags(tenantId);

        return new OverviewStatsResponse(
                totalBooks,
                availableBooks,
                issuedBooks,
                totalShelves,
                activeSessions,
                closedSessions,
                totalScanEvents,
                departmentDistribution,
                shelfDistribution,
                criticalFlags
        );
    }

    private CriticalFlags buildCriticalFlags(String tenantId) {
        Optional<AuditSession> latestOpt = auditSessionRepository.findTopByTenantIdOrderByStartedAtDesc(tenantId);
        if (latestOpt.isEmpty()) {
            return new CriticalFlags(null, null, 0, 0, 0);
        }
        AuditSession latest = latestOpt.get();
        AuditSummaryResponse summary = auditService.getSummary(latest.getId());
        int unknownCount = (int) summary.misplaced().stream()
                .filter(m -> "Unknown".equals(m.registeredShelf()))
                .count();
        return new CriticalFlags(
                latest.getId(),
                latest.getStatus(),
                summary.missingCount(),
                summary.misplacedCount(),
                unknownCount
        );
    }
}
