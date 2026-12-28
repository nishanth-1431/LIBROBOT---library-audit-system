package com.librobot.audit;

import com.librobot.audit.dto.*;
import com.librobot.common.ResourceNotFoundException;
import com.librobot.common.TenantContext;
import com.librobot.inventory.BookRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates audit session lifecycle, idempotent scan-event ingestion,
 * and dynamic classification summaries by adapting JPA repositories to the
 * pure framework-free ClassificationService.
 */
@Service
public class AuditService {

    private final AuditSessionRepository auditSessionRepository;
    private final ScanEventRepository scanEventRepository;
    private final BookRepository bookRepository;
    private final ClassificationService classificationService;
    private final ScanEventPersistenceService scanEventPersistenceService;

    public AuditService(
            AuditSessionRepository auditSessionRepository,
            ScanEventRepository scanEventRepository,
            BookRepository bookRepository,
            ClassificationService classificationService,
            ScanEventPersistenceService scanEventPersistenceService
    ) {
        this.auditSessionRepository = auditSessionRepository;
        this.scanEventRepository = scanEventRepository;
        this.bookRepository = bookRepository;
        this.classificationService = classificationService;
        this.scanEventPersistenceService = scanEventPersistenceService;
    }

    @Transactional
    public AuditSessionResponse createSession(CreateAuditSessionRequest request) {
        String tenantId = TenantContext.getTenantId();
        String sessionId = UUID.randomUUID().toString();
        String targetShelf = normalizeTargetShelf(request != null ? request.targetShelf() : null);
        String startedBy = (request != null && request.startedBy() != null && !request.startedBy().isBlank())
                ? request.startedBy().trim()
                : null;
        String cameraSource = (request != null && request.cameraSource() != null && !request.cameraSource().isBlank())
                ? request.cameraSource().trim()
                : null;

        AuditSession session = new AuditSession(sessionId, tenantId, startedBy, targetShelf, cameraSource);
        AuditSession saved = auditSessionRepository.save(session);
        return toSessionResponse(saved, 0L, 0L);
    }

    @Transactional(readOnly = true)
    public AuditSessionResponse getSession(String sessionId) {
        String tenantId = TenantContext.getTenantId();
        AuditSession session = findSessionOrThrow(sessionId, tenantId);
        long totalEvents = scanEventRepository.countByTenantIdAndSessionId(tenantId, session.getId());
        long uniqueBarcodes = scanEventRepository.countDistinctBarcodesByTenantIdAndSessionId(tenantId, session.getId());
        return toSessionResponse(session, totalEvents, uniqueBarcodes);
    }

    @Transactional
    public AuditSessionResponse resetSession(String sessionId) {
        String tenantId = TenantContext.getTenantId();
        AuditSession session = findSessionOrThrow(sessionId, tenantId);
        if (session.getStatus() == AuditSessionStatus.CLOSED) {
            throw new IllegalStateException("Closed audit session '" + sessionId + "' cannot be reset");
        }
        scanEventRepository.deleteByTenantIdAndSessionId(tenantId, session.getId());
        session.setUpdatedAt(Instant.now());
        auditSessionRepository.save(session);
        return toSessionResponse(session, 0L, 0L);
    }

    @Transactional
    public AuditSessionResponse closeSession(String sessionId) {
        String tenantId = TenantContext.getTenantId();
        AuditSession session = findSessionOrThrow(sessionId, tenantId);
        if (session.getStatus() != AuditSessionStatus.CLOSED) {
            session.setStatus(AuditSessionStatus.CLOSED);
            session.setEndedAt(Instant.now());
            session.setUpdatedAt(Instant.now());
            auditSessionRepository.save(session);
        }
        long totalEvents = scanEventRepository.countByTenantIdAndSessionId(tenantId, session.getId());
        long uniqueBarcodes = scanEventRepository.countDistinctBarcodesByTenantIdAndSessionId(tenantId, session.getId());
        return toSessionResponse(session, totalEvents, uniqueBarcodes);
    }

    /**
     * Deliberately non-transactional wrapper so concurrent duplicate eventId races
     * trigger DataIntegrityViolationException inside recordScanEvent() and are safely
     * recovered in a clean read-only lookup transaction.
     */
    public ScanEventIngestResponse ingestScanEvent(ScanEventRequest request) {
        String tenantId = TenantContext.getTenantId();
        try {
            return scanEventPersistenceService.recordScanEvent(tenantId, request);
        } catch (DataIntegrityViolationException ex) {
            return scanEventPersistenceService.buildDuplicateEventResponse(tenantId, request);
        }
    }

    @Transactional(readOnly = true)
    public AuditSummaryResponse getSummary(String sessionId) {
        String tenantId = TenantContext.getTenantId();
        AuditSession session = findSessionOrThrow(sessionId, tenantId);

        long totalEvents = scanEventRepository.countByTenantIdAndSessionId(tenantId, session.getId());
        Set<String> distinctBarcodes = new LinkedHashSet<>(
                scanEventRepository.findDistinctBarcodesByTenantIdAndSessionId(tenantId, session.getId())
        );

        List<CatalogBook> catalog = bookRepository.findAllByTenantId(tenantId).stream()
                .map(ScanEventPersistenceService::toCatalogBook)
                .toList();

        ClassificationResult result = classificationService.classify(
                catalog,
                session.getTargetShelf(),
                distinctBarcodes
        );

        List<AuditBookItemResponse> available = result.available().stream()
                .map(AuditService::toBookItemResponse)
                .toList();
        List<AuditBookItemResponse> missing = result.missing().stream()
                .map(AuditService::toBookItemResponse)
                .toList();
        List<AuditBookItemResponse> safelyIssued = result.safelyIssued().stream()
                .map(AuditService::toBookItemResponse)
                .toList();
        List<MisplacedBookResponse> misplaced = result.misplaced().stream()
                .map(AuditService::toMisplacedResponse)
                .toList();

        return new AuditSummaryResponse(
                session.getId(),
                result.targetShelf(),
                session.getStatus(),
                available.size(),
                missing.size(),
                safelyIssued.size(),
                misplaced.size(),
                totalEvents,
                distinctBarcodes.size(),
                available,
                missing,
                safelyIssued,
                misplaced
        );
    }

    @Transactional(readOnly = true)
    public List<AuditBookItemResponse> getFound(String sessionId) {
        return getSummary(sessionId).available();
    }

    @Transactional(readOnly = true)
    public List<AuditBookItemResponse> getMissing(String sessionId) {
        return getSummary(sessionId).missing();
    }

    @Transactional(readOnly = true)
    public List<MisplacedBookResponse> getMisplaced(String sessionId) {
        return getSummary(sessionId).misplaced();
    }

    private AuditSession findSessionOrThrow(String sessionId, String tenantId) {
        String id = sessionId != null ? sessionId.trim() : "";
        return auditSessionRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("AuditSession", "id", id));
    }

    private static String normalizeTargetShelf(String rawTarget) {
        if (rawTarget == null) {
            return null;
        }
        String trimmed = rawTarget.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static AuditSessionResponse toSessionResponse(AuditSession session, long totalEvents, long uniqueBarcodes) {
        return new AuditSessionResponse(
                session.getId(),
                session.getTargetShelf(),
                session.getStatus(),
                session.getStartedBy(),
                session.getCameraSource(),
                session.getStartedAt(),
                session.getEndedAt(),
                totalEvents,
                uniqueBarcodes
        );
    }

    private static AuditBookItemResponse toBookItemResponse(CatalogBook book) {
        return new AuditBookItemResponse(
                book.barcode(),
                book.title(),
                book.author(),
                book.department(),
                book.status(),
                book.shelfCode()
        );
    }

    private static MisplacedBookResponse toMisplacedResponse(MisplacedBookItem item) {
        return new MisplacedBookResponse(
                item.barcode(),
                item.title(),
                item.author(),
                item.department(),
                item.registeredShelf(),
                item.foundOnShelf()
        );
    }
}
