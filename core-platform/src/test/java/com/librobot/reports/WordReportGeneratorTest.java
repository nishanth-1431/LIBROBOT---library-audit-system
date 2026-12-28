package com.librobot.reports;

import com.librobot.audit.AuditSessionStatus;
import com.librobot.audit.dto.AuditBookItemResponse;
import com.librobot.audit.dto.AuditSessionResponse;
import com.librobot.audit.dto.AuditSummaryResponse;
import com.librobot.audit.dto.MisplacedBookResponse;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WordReportGeneratorTest {

    private final WordReportGenerator generator = new WordReportGenerator();

    @Test
    @DisplayName("Generates .docx with header, summary counts, missing books grouped by shelf, and misplaced/unknown table")
    void generate_WithMissingAndMisplaced_ContainsLegacySections() throws IOException {
        Instant started = Instant.parse("2026-12-28T10:00:00Z");
        Instant ended = Instant.parse("2026-12-28T10:01:00Z");

        AuditSessionResponse session = new AuditSessionResponse(
                "sess-123", "C1", AuditSessionStatus.CLOSED, "Nishanth", "camera-0", started, ended, 4L, 3L
        );
        AuditSummaryResponse summary = new AuditSummaryResponse(
                "sess-123",
                "C1",
                AuditSessionStatus.CLOSED,
                2,
                2,
                1,
                2,
                4L,
                3L,
                List.of(new AuditBookItemResponse("CS-101", "CLRS", "Cormen", "CS", "AVAILABLE", "C1")),
                List.of(
                        new AuditBookItemResponse("CS-102", "Clean Code", "Martin", "CS", "AVAILABLE", "C1"),
                        new AuditBookItemResponse("F1-201", "Circuits", "Sedra", "ECE", "AVAILABLE", "F1")
                ),
                List.of(new AuditBookItemResponse("CS-103", "Design Patterns", "GoF", "CS", "ISSUED", "C1")),
                List.of(
                        new MisplacedBookResponse("ME-301", "Thermo", "Cengel", "Mech", "E1", "C1"),
                        new MisplacedBookResponse("GUEST-99", "Unknown Book", "Unknown", "Unknown", "Unknown", "C1")
                )
        );

        byte[] bytes = generator.generate(session, summary, ended);
        assertThat(bytes).isNotEmpty();

        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            List<String> text = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(text).contains(
                    "Libro-Bot Audit Report",
                    "Scan Operator: Nishanth",
                    "Session ID: sess-123",
                    "Target Shelf: C1",
                    "Session Duration: 60.00s",
                    "Avg Scan Speed: 15.00 sec/book",
                    "Found (Available): 2",
                    "Missing: 2",
                    "Safely Issued: 1",
                    "Misplaced (Wrong Shelf): 2",
                    "Shelf C1",
                    "Shelf F1",
                    "WARNING: The following books were found on the wrong shelf."
            );

            List<XWPFTable> tables = doc.getTables();
            // 2 missing tables (C1, F1) + 1 misplaced table
            assertThat(tables).hasSize(3);
            assertThat(tables.get(2).getRow(1).getCell(0).getText()).isEqualTo("ME-301");
            assertThat(tables.get(2).getRow(2).getCell(0).getText()).isEqualTo("GUEST-99");
            assertThat(tables.get(2).getRow(2).getCell(1).getText()).isEqualTo("Unknown Book");
            assertThat(tables.get(2).getRow(2).getCell(2).getText()).isEqualTo("Unknown");
        }
    }

    @Test
    @DisplayName("Generates clean empty-state paragraphs when no books are missing or misplaced")
    void generate_AllAccountedFor_ContainsCleanMessages() throws IOException {
        Instant now = Instant.parse("2026-12-28T10:00:00Z");
        AuditSessionResponse session = new AuditSessionResponse(
                "sess-clean", null, AuditSessionStatus.ACTIVE, null, null, now, null, 0L, 0L
        );
        AuditSummaryResponse summary = new AuditSummaryResponse(
                "sess-clean", null, AuditSessionStatus.ACTIVE, 0, 0, 0, 0, 0L, 0L,
                List.of(), List.of(), List.of(), List.of()
        );

        byte[] bytes = generator.generate(session, summary, now);
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            List<String> text = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(text).contains(
                    "Scan Operator: Library Admin",
                    "Target Shelf: All Shelves",
                    "Avg Scan Speed: N/A",
                    "All books accounted for!",
                    "No misplaced items detected."
            );
            assertThat(doc.getTables()).isEmpty();
        }
    }
}
