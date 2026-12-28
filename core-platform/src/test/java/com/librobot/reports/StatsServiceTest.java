package com.librobot.reports;

import com.librobot.audit.AuditService;
import com.librobot.audit.AuditSession;
import com.librobot.audit.AuditSessionRepository;
import com.librobot.audit.AuditSessionStatus;
import com.librobot.audit.ScanEventRepository;
import com.librobot.audit.dto.AuditSummaryResponse;
import com.librobot.audit.dto.MisplacedBookResponse;
import com.librobot.common.TenantContext;
import com.librobot.inventory.BookRepository;
import com.librobot.inventory.BookStatus;
import com.librobot.inventory.ShelfRepository;
import com.librobot.reports.dto.OverviewStatsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StatsServiceTest {

    @Mock
    private BookRepository bookRepository;

    @Mock
    private ShelfRepository shelfRepository;

    @Mock
    private AuditSessionRepository auditSessionRepository;

    @Mock
    private ScanEventRepository scanEventRepository;

    @Mock
    private AuditService auditService;

    @InjectMocks
    private StatsService statsService;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("getOverview returns KPIs, distributions, and critical flags from latest session")
    void getOverview_WithLatestSession() {
        when(bookRepository.countByTenantId("default-tenant")).thenReturn(30L);
        when(bookRepository.countByTenantIdAndStatus("default-tenant", BookStatus.AVAILABLE)).thenReturn(21L);
        when(bookRepository.countByTenantIdAndStatus("default-tenant", BookStatus.ISSUED)).thenReturn(9L);
        when(shelfRepository.countByTenantId("default-tenant")).thenReturn(3L);
        when(auditSessionRepository.countByTenantIdAndStatus("default-tenant", AuditSessionStatus.ACTIVE)).thenReturn(1L);
        when(auditSessionRepository.countByTenantIdAndStatus("default-tenant", AuditSessionStatus.CLOSED)).thenReturn(2L);
        when(scanEventRepository.countByTenantId("default-tenant")).thenReturn(45L);
        when(bookRepository.countByDepartmentForTenant("default-tenant")).thenReturn(List.of(
                new Object[]{"Computer Science", 10L},
                new Object[]{"Electronics", 10L}
        ));
        when(bookRepository.countByShelfForTenant("default-tenant")).thenReturn(List.of(
                new Object[]{"C1", 10L},
                new Object[]{"F1", 10L}
        ));

        AuditSession latest = new AuditSession("sess-latest", "default-tenant", "admin", "C1", "camera-0");
        when(auditSessionRepository.findTopByTenantIdOrderByStartedAtDesc("default-tenant"))
                .thenReturn(Optional.of(latest));
        when(auditService.getSummary("sess-latest")).thenReturn(new AuditSummaryResponse(
                "sess-latest", "C1", AuditSessionStatus.ACTIVE, 5, 2, 3, 2, 7L, 6L,
                List.of(), List.of(), List.of(),
                List.of(
                        new MisplacedBookResponse("EC-201", "Circuits", "Sedra", "ECE", "F1", "C1"),
                        new MisplacedBookResponse("GUEST-9", "Unknown Book", "Unknown", "Unknown", "Unknown", "C1")
                )
        ));

        OverviewStatsResponse response = statsService.getOverview();

        assertThat(response.totalBooks()).isEqualTo(30L);
        assertThat(response.availableBooks()).isEqualTo(21L);
        assertThat(response.issuedBooks()).isEqualTo(9L);
        assertThat(response.totalShelves()).isEqualTo(3L);
        assertThat(response.activeSessions()).isEqualTo(1L);
        assertThat(response.closedSessions()).isEqualTo(2L);
        assertThat(response.totalScanEvents()).isEqualTo(45L);
        assertThat(response.departmentDistribution()).hasSize(2);
        assertThat(response.shelfDistribution()).hasSize(2);
        assertThat(response.criticalFlags().latestSessionId()).isEqualTo("sess-latest");
        assertThat(response.criticalFlags().missingCount()).isEqualTo(2);
        assertThat(response.criticalFlags().misplacedCount()).isEqualTo(2);
        assertThat(response.criticalFlags().unknownBarcodeCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("getOverview returns zeroed critical flags when no audit sessions exist")
    void getOverview_NoSessions() {
        when(bookRepository.countByTenantId("default-tenant")).thenReturn(0L);
        when(bookRepository.countByTenantIdAndStatus("default-tenant", BookStatus.AVAILABLE)).thenReturn(0L);
        when(bookRepository.countByTenantIdAndStatus("default-tenant", BookStatus.ISSUED)).thenReturn(0L);
        when(shelfRepository.countByTenantId("default-tenant")).thenReturn(0L);
        when(auditSessionRepository.countByTenantIdAndStatus("default-tenant", AuditSessionStatus.ACTIVE)).thenReturn(0L);
        when(auditSessionRepository.countByTenantIdAndStatus("default-tenant", AuditSessionStatus.CLOSED)).thenReturn(0L);
        when(scanEventRepository.countByTenantId("default-tenant")).thenReturn(0L);
        when(bookRepository.countByDepartmentForTenant("default-tenant")).thenReturn(List.of());
        when(bookRepository.countByShelfForTenant("default-tenant")).thenReturn(List.of());
        when(auditSessionRepository.findTopByTenantIdOrderByStartedAtDesc("default-tenant"))
                .thenReturn(Optional.empty());

        OverviewStatsResponse response = statsService.getOverview();

        assertThat(response.criticalFlags().latestSessionId()).isNull();
        assertThat(response.criticalFlags().missingCount()).isZero();
        assertThat(response.criticalFlags().misplacedCount()).isZero();
        assertThat(response.criticalFlags().unknownBarcodeCount()).isZero();
    }
}
