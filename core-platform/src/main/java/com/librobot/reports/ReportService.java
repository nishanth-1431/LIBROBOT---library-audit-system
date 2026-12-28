package com.librobot.reports;

import com.librobot.audit.AuditService;
import com.librobot.audit.dto.AuditSessionResponse;
import com.librobot.audit.dto.AuditSummaryResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;

/**
 * Generates downloadable Word (.docx) audit reports for persisted audit sessions.
 */
@Service
public class ReportService {

    private final AuditService auditService;
    private final WordReportGenerator wordReportGenerator;

    public ReportService(AuditService auditService) {
        this.auditService = auditService;
        this.wordReportGenerator = new WordReportGenerator();
    }

    @Transactional(readOnly = true)
    public byte[] generateWordReport(String sessionId) throws IOException {
        AuditSessionResponse session = auditService.getSession(sessionId);
        AuditSummaryResponse summary = auditService.getSummary(sessionId);
        return wordReportGenerator.generate(session, summary, Instant.now());
    }
}
