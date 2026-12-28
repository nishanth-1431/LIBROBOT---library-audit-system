package com.librobot.audit;

import com.librobot.audit.dto.ScanEventIngestResponse;
import com.librobot.audit.dto.ScanEventRequest;
import com.librobot.common.ResourceNotFoundException;
import com.librobot.inventory.Book;
import com.librobot.inventory.BookRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Transactional persistence boundary for single scan-event ingestion.
 * Kept separate from AuditService so DataIntegrityViolationException from concurrent
 * duplicate eventId races can be caught outside a poisoned Hibernate session.
 */
@Service
public class ScanEventPersistenceService {

    private final AuditSessionRepository auditSessionRepository;
    private final ScanEventRepository scanEventRepository;
    private final BookRepository bookRepository;
    private final ClassificationService classificationService;

    public ScanEventPersistenceService(
            AuditSessionRepository auditSessionRepository,
            ScanEventRepository scanEventRepository,
            BookRepository bookRepository,
            ClassificationService classificationService
    ) {
        this.auditSessionRepository = auditSessionRepository;
        this.scanEventRepository = scanEventRepository;
        this.bookRepository = bookRepository;
        this.classificationService = classificationService;
    }

    @Transactional
    public ScanEventIngestResponse recordScanEvent(String tenantId, ScanEventRequest request) {
        String eventId = request.eventId().trim();
        String sessionId = request.sessionId().trim();
        String barcode = request.barcode().trim();

        // 1. Validate session exists for this tenant and is still ACTIVE
        AuditSession session = auditSessionRepository.findByIdAndTenantId(sessionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AuditSession", "id", sessionId));

        if (session.getStatus() == AuditSessionStatus.CLOSED) {
            throw new IllegalStateException("Audit session '" + sessionId + "' is closed and rejects new scan events");
        }

        // 2. Idempotency check for repeated eventId (network retry)
        Optional<ScanEvent> existingEvent = scanEventRepository.findByTenantIdAndEventId(tenantId, eventId);
        if (existingEvent.isPresent()) {
            ScanEvent ev = existingEvent.get();
            return new ScanEventIngestResponse(
                    ev.getEventId(),
                    ev.getSessionId(),
                    ev.getBarcode(),
                    ev.getClassification(),
                    true,
                    false,
                    true,
                    "Duplicate eventId ignored (idempotent retry)"
            );
        }

        // 3. Check whether this barcode was already seen in this session (D3)
        boolean alreadyScanned = scanEventRepository.existsByTenantIdAndSessionIdAndBarcode(tenantId, sessionId, barcode);

        // 4. Adapt tenant-scoped JPA Books to pure CatalogBook records and classify via ClassificationService
        List<CatalogBook> catalog = bookRepository.findAllByTenantId(tenantId).stream()
                .map(ScanEventPersistenceService::toCatalogBook)
                .toList();
        AuditClassification classification = classificationService.classifyScanEvent(
                catalog,
                session.getTargetShelf(),
                barcode
        );

        // 5. Store every distinct eventId as an audit trail (including UNKNOWN per D2)
        ScanEvent event = new ScanEvent(
                tenantId,
                sessionId,
                eventId,
                barcode,
                session.getTargetShelf(),
                classification,
                request.confidence(),
                request.source() != null ? request.source().trim() : null
        );
        if (request.capturedAt() != null) {
            event.setScannedAt(request.capturedAt());
        } else {
            event.setScannedAt(Instant.now());
        }

        scanEventRepository.saveAndFlush(event);

        return new ScanEventIngestResponse(
                eventId,
                sessionId,
                barcode,
                classification,
                false,
                !alreadyScanned,
                alreadyScanned,
                alreadyScanned
                        ? "Scan recorded; barcode already seen in session"
                        : "Scan recorded; new barcode for session"
        );
    }

    @Transactional(readOnly = true)
    public ScanEventIngestResponse buildDuplicateEventResponse(String tenantId, ScanEventRequest request) {
        String eventId = request.eventId().trim();
        Optional<ScanEvent> existingOpt = scanEventRepository.findByTenantIdAndEventId(tenantId, eventId);
        if (existingOpt.isPresent()) {
            ScanEvent ev = existingOpt.get();
            return new ScanEventIngestResponse(
                    ev.getEventId(),
                    ev.getSessionId(),
                    ev.getBarcode(),
                    ev.getClassification(),
                    true,
                    false,
                    true,
                    "Duplicate eventId ignored (idempotent retry)"
            );
        }
        // Fallback if a concurrent race belonged to another tenant (never leak cross-tenant details)
        return new ScanEventIngestResponse(
                eventId,
                request.sessionId().trim(),
                request.barcode().trim(),
                AuditClassification.UNKNOWN,
                true,
                false,
                true,
                "Duplicate eventId ignored (idempotent retry)"
        );
    }

    static CatalogBook toCatalogBook(Book book) {
        return new CatalogBook(
                book.getBarcode(),
                book.getTitle(),
                book.getAuthor(),
                book.getDepartment(),
                book.getStatus() != null ? book.getStatus().name() : "AVAILABLE",
                book.getShelfCode()
        );
    }
}
