package com.librobot.audit;

import com.librobot.audit.dto.*;
import com.librobot.common.ResourceNotFoundException;
import com.librobot.common.TenantContext;
import com.librobot.inventory.Book;
import com.librobot.inventory.BookRepository;
import com.librobot.inventory.BookStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditSessionRepository auditSessionRepository;

    @Mock
    private ScanEventRepository scanEventRepository;

    @Mock
    private BookRepository bookRepository;

    @Mock
    private ScanEventPersistenceService scanEventPersistenceService;

    private AuditService auditService;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        auditService = new AuditService(
                auditSessionRepository,
                scanEventRepository,
                bookRepository,
                new ClassificationService(),
                scanEventPersistenceService
        );
    }

    @Test
    @DisplayName("createSession normalizes blank targetShelf to null (whole library mode)")
    void createSession_BlankTargetShelf_NormalizedToNull() {
        when(auditSessionRepository.save(any(AuditSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AuditSessionResponse response = auditService.createSession(
                new CreateAuditSessionRequest("   ", "admin", "camera-0")
        );

        assertThat(response.id()).isNotBlank();
        assertThat(response.targetShelf()).isNull();
        assertThat(response.status()).isEqualTo(AuditSessionStatus.ACTIVE);
        assertThat(response.startedBy()).isEqualTo("admin");
    }

    @Test
    @DisplayName("createSession trims and fixes targetShelf at creation")
    void createSession_TrimsTargetShelf() {
        when(auditSessionRepository.save(any(AuditSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AuditSessionResponse response = auditService.createSession(
                new CreateAuditSessionRequest(" C1 ", "librarian", "camera-1")
        );

        assertThat(response.targetShelf()).isEqualTo("C1");
    }

    @Test
    @DisplayName("resetSession deletes scan events on active session while keeping targetShelf")
    void resetSession_Active_DeletesScanEvents() {
        AuditSession session = new AuditSession("sess-1", "default-tenant", "admin", "C1", "camera-0");
        when(auditSessionRepository.findByIdAndTenantId("sess-1", "default-tenant"))
                .thenReturn(Optional.of(session));

        AuditSessionResponse response = auditService.resetSession("sess-1");

        verify(scanEventRepository).deleteByTenantIdAndSessionId("default-tenant", "sess-1");
        assertThat(response.targetShelf()).isEqualTo("C1");
        assertThat(response.totalEvents()).isZero();
        assertThat(response.uniqueBarcodes()).isZero();
    }

    @Test
    @DisplayName("resetSession throws IllegalStateException when session is closed")
    void resetSession_Closed_ThrowsConflict() {
        AuditSession session = new AuditSession("sess-2", "default-tenant", "admin", "C1", "camera-0");
        session.setStatus(AuditSessionStatus.CLOSED);
        when(auditSessionRepository.findByIdAndTenantId("sess-2", "default-tenant"))
                .thenReturn(Optional.of(session));

        assertThatThrownBy(() -> auditService.resetSession("sess-2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sess-2");

        verify(scanEventRepository, never()).deleteByTenantIdAndSessionId(any(), any());
    }

    @Test
    @DisplayName("closeSession marks session CLOSED and sets endedAt")
    void closeSession_Success() {
        AuditSession session = new AuditSession("sess-3", "default-tenant", "admin", "F1", "camera-0");
        when(auditSessionRepository.findByIdAndTenantId("sess-3", "default-tenant"))
                .thenReturn(Optional.of(session));
        when(scanEventRepository.countByTenantIdAndSessionId("default-tenant", "sess-3")).thenReturn(5L);
        when(scanEventRepository.countDistinctBarcodesByTenantIdAndSessionId("default-tenant", "sess-3")).thenReturn(3L);

        AuditSessionResponse response = auditService.closeSession("sess-3");

        assertThat(response.status()).isEqualTo(AuditSessionStatus.CLOSED);
        assertThat(response.endedAt()).isNotNull();
        assertThat(response.totalEvents()).isEqualTo(5L);
        assertThat(response.uniqueBarcodes()).isEqualTo(3L);
        verify(auditSessionRepository).save(session);
    }

    @Test
    @DisplayName("ingestScanEvent recovers gracefully from concurrent duplicate eventId race")
    void ingestScanEvent_ConcurrentDuplicate_ReturnsIdempotentResponse() {
        ScanEventRequest request = new ScanEventRequest(
                "evt-race-1", "sess-1", "CS-101", "CODE128", 0.99, null, "camera-0", null, null
        );
        ScanEventIngestResponse dupResponse = new ScanEventIngestResponse(
                "evt-race-1", "sess-1", "CS-101", AuditClassification.AVAILABLE, true, false, true,
                "Duplicate eventId ignored (idempotent retry)"
        );

        when(scanEventPersistenceService.recordScanEvent("default-tenant", request))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry"));
        when(scanEventPersistenceService.buildDuplicateEventResponse("default-tenant", request))
                .thenReturn(dupResponse);

        ScanEventIngestResponse result = auditService.ingestScanEvent(request);

        assertThat(result.duplicateEvent()).isTrue();
        assertThat(result.newBarcode()).isFalse();
        assertThat(result.eventId()).isEqualTo("evt-race-1");
    }

    @Test
    @DisplayName("getSummary adapts tenant JPA books to ClassificationService and includes unknown barcodes in misplaced")
    void getSummary_AdaptsCatalogAndIncludesUnknown() {
        AuditSession session = new AuditSession("sess-sum", "default-tenant", "admin", "C1", "camera-0");
        when(auditSessionRepository.findByIdAndTenantId("sess-sum", "default-tenant"))
                .thenReturn(Optional.of(session));
        when(scanEventRepository.countByTenantIdAndSessionId("default-tenant", "sess-sum")).thenReturn(4L);
        when(scanEventRepository.findDistinctBarcodesByTenantIdAndSessionId("default-tenant", "sess-sum"))
                .thenReturn(List.of("CS-101", "GUEST-99"));

        Book b1 = new Book("default-tenant", "CS-101", "Algorithms", "Cormen", "CS", BookStatus.AVAILABLE, "C1");
        Book b2 = new Book("default-tenant", "CS-102", "Clean Code", "Martin", "CS", BookStatus.AVAILABLE, "C1");
        Book b3 = new Book("default-tenant", "CS-103", "Design Patterns", "GoF", "CS", BookStatus.ISSUED, "C1");
        when(bookRepository.findAllByTenantId("default-tenant")).thenReturn(List.of(b1, b2, b3));

        AuditSummaryResponse summary = auditService.getSummary("sess-sum");

        assertThat(summary.availableCount()).isEqualTo(1);
        assertThat(summary.missingCount()).isEqualTo(1);
        assertThat(summary.safelyIssuedCount()).isEqualTo(1);
        assertThat(summary.misplacedCount()).isEqualTo(1);
        assertThat(summary.totalEvents()).isEqualTo(4L);
        assertThat(summary.uniqueBarcodes()).isEqualTo(2L);
        assertThat(summary.misplaced().get(0).barcode()).isEqualTo("GUEST-99");
        assertThat(summary.misplaced().get(0).author()).isEqualTo("Unknown");
    }

    @Test
    @DisplayName("getSession throws ResourceNotFoundException when session does not exist for tenant")
    void getSession_NotFound() {
        when(auditSessionRepository.findByIdAndTenantId("missing-id", "default-tenant"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> auditService.getSession("missing-id"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("ScanEventPersistenceService stores UNKNOWN classification for uncataloged barcode per D2")
    void persistenceService_UnknownBarcode_StoredAsUnknown() {
        ScanEventPersistenceService realPersistence = new ScanEventPersistenceService(
                auditSessionRepository, scanEventRepository, bookRepository, new ClassificationService()
        );
        AuditSession session = new AuditSession("sess-unk", "default-tenant", "admin", "C1", "camera-0");
        when(auditSessionRepository.findByIdAndTenantId("sess-unk", "default-tenant"))
                .thenReturn(Optional.of(session));
        when(scanEventRepository.findByTenantIdAndEventId("default-tenant", "evt-unk")).thenReturn(Optional.empty());
        when(scanEventRepository.existsByTenantIdAndSessionIdAndBarcode("default-tenant", "sess-unk", "GUEST-1"))
                .thenReturn(false);
        when(bookRepository.findAllByTenantId("default-tenant")).thenReturn(List.of());

        ScanEventIngestResponse resp = realPersistence.recordScanEvent(
                "default-tenant",
                new ScanEventRequest("evt-unk", "sess-unk", "GUEST-1", "CODE128", 0.95, null, "camera-0", null, null)
        );

        assertThat(resp.classification()).isEqualTo(AuditClassification.UNKNOWN);
        assertThat(resp.newBarcode()).isTrue();
        assertThat(resp.duplicateBarcode()).isFalse();

        ArgumentCaptor<ScanEvent> captor = ArgumentCaptor.forClass(ScanEvent.class);
        verify(scanEventRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getClassification()).isEqualTo(AuditClassification.UNKNOWN);
        assertThat(captor.getValue().getBarcode()).isEqualTo("GUEST-1");
    }

    @Test
    @DisplayName("ScanEventPersistenceService throws IllegalStateException for closed session")
    void persistenceService_ClosedSession_Rejected() {
        ScanEventPersistenceService realPersistence = new ScanEventPersistenceService(
                auditSessionRepository, scanEventRepository, bookRepository, new ClassificationService()
        );
        AuditSession session = new AuditSession("sess-closed", "default-tenant", "admin", "C1", "camera-0");
        session.setStatus(AuditSessionStatus.CLOSED);
        when(auditSessionRepository.findByIdAndTenantId("sess-closed", "default-tenant"))
                .thenReturn(Optional.of(session));

        assertThatThrownBy(() -> realPersistence.recordScanEvent(
                "default-tenant",
                new ScanEventRequest("evt-1", "sess-closed", "CS-101", "CODE128", 0.9, null, "camera-0", null, null)
        )).isInstanceOf(IllegalStateException.class);
    }
}
