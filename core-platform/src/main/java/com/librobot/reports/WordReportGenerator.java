package com.librobot.reports;

import com.librobot.audit.dto.AuditBookItemResponse;
import com.librobot.audit.dto.AuditSessionResponse;
import com.librobot.audit.dto.AuditSummaryResponse;
import com.librobot.audit.dto.MisplacedBookResponse;
import org.apache.poi.xwpf.usermodel.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Pure Apache POI XWPF generator producing Word (.docx) audit reports matching
 * legacy/backend/app.py (/export_word) and docs/legacy-behaviour.md Section 5.
 * Zero Spring or database dependencies for easy unit testing.
 */
public class WordReportGenerator {

    private static final DateTimeFormatter REPORT_TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public byte[] generate(AuditSessionResponse session, AuditSummaryResponse summary, Instant generatedAt) throws IOException {
        Instant reportTime = generatedAt != null ? generatedAt : Instant.now();
        Instant endTime = session.endedAt() != null ? session.endedAt() : reportTime;
        double durationSeconds = Math.max(0.0, Duration.between(session.startedAt(), endTime).toMillis() / 1000.0);
        String avgSpeed = summary.totalEvents() > 0
                ? String.format(Locale.US, "%.2f sec/book", durationSeconds / summary.totalEvents())
                : "N/A";

        String operator = (session.startedBy() != null && !session.startedBy().isBlank())
                ? session.startedBy()
                : "Library Admin";
        String targetShelfLabel = (summary.targetShelf() != null && !summary.targetShelf().isBlank())
                ? summary.targetShelf()
                : "All Shelves";
        String formattedTime = REPORT_TIMESTAMP_FORMAT.format(LocalDateTime.ofInstant(reportTime, ZoneOffset.UTC));

        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // 1. Document Header
            addHeading(doc, "Libro-Bot Audit Report", 20, true, "1E3A8A");

            // 2. Metadata Paragraphs
            addParagraph(doc, "Scan Operator: " + operator);
            addParagraph(doc, "Session ID: " + session.id());
            addParagraph(doc, "System Version: Libro-Bot Core v3.0");
            addParagraph(doc, "Report Generated: " + formattedTime + " UTC");

            // 3. Summary Section
            addHeading(doc, "Summary", 15, true, "111827");
            addParagraph(doc, "Target Shelf: " + targetShelfLabel);
            addParagraph(doc, String.format(Locale.US, "Session Duration: %.2fs", durationSeconds));
            addParagraph(doc, "Avg Scan Speed: " + avgSpeed);
            addParagraph(doc, "Found (Available): " + summary.availableCount());
            addParagraph(doc, "Missing: " + summary.missingCount());
            addParagraph(doc, "Safely Issued: " + summary.safelyIssuedCount());
            addParagraph(doc, "Misplaced (Wrong Shelf): " + summary.misplacedCount());

            // 4. Missing Books Section (grouped by shelf)
            addHeading(doc, "Missing Books", 15, true, "111827");
            if (summary.missing().isEmpty()) {
                addParagraph(doc, "All books accounted for!");
            } else {
                Map<String, List<AuditBookItemResponse>> byShelf = new TreeMap<>();
                for (AuditBookItemResponse book : summary.missing()) {
                    String shelf = (book.shelfCode() != null && !book.shelfCode().isBlank()) ? book.shelfCode() : "A1";
                    byShelf.computeIfAbsent(shelf, k -> new ArrayList<>()).add(book);
                }

                for (Map.Entry<String, List<AuditBookItemResponse>> entry : byShelf.entrySet()) {
                    addHeading(doc, "Shelf " + entry.getKey(), 13, true, "374151");
                    XWPFTable table = doc.createTable(1, 4);
                    setRowText(table.getRow(0), true, "Barcode", "Book Name", "Author", "Department");
                    for (AuditBookItemResponse b : entry.getValue()) {
                        XWPFTableRow row = table.createRow();
                        setRowText(
                                row,
                                false,
                                safe(b.barcode()),
                                safe(b.title()),
                                safe(b.author()),
                                safe(b.department())
                        );
                    }
                    doc.createParagraph();
                }
            }

            // 5. Misplaced Books Section (includes unknown barcodes per D2)
            addHeading(doc, "Misplaced Books (Wrong Shelf)", 15, true, "111827");
            if (summary.misplaced().isEmpty()) {
                addParagraph(doc, "No misplaced items detected.");
            } else {
                addParagraph(doc, "WARNING: The following books were found on the wrong shelf.");
                XWPFTable table = doc.createTable(1, 4);
                setRowText(table.getRow(0), true, "Barcode", "Book Name", "Registered Shelf", "Found On Shelf");
                for (MisplacedBookResponse m : summary.misplaced()) {
                    XWPFTableRow row = table.createRow();
                    setRowText(
                            row,
                            false,
                            safe(m.barcode()),
                            safe(m.title()),
                            safe(m.registeredShelf()),
                            safe(m.foundOnShelf())
                    );
                }
            }

            doc.write(out);
            return out.toByteArray();
        }
    }

    private static void addHeading(XWPFDocument doc, String text, int fontSize, boolean bold, String colorHex) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingBefore(180);
        p.setSpacingAfter(80);
        XWPFRun run = p.createRun();
        run.setText(text);
        run.setFontSize(fontSize);
        run.setBold(bold);
        run.setColor(colorHex);
    }

    private static void addParagraph(XWPFDocument doc, String text) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingAfter(40);
        XWPFRun run = p.createRun();
        run.setText(text);
        run.setFontSize(11);
    }

    private static void setRowText(XWPFTableRow row, boolean bold, String... values) {
        for (int i = 0; i < values.length; i++) {
            XWPFTableCell cell = row.getCell(i);
            if (cell == null) {
                cell = row.addNewTableCell();
            }
            XWPFParagraph p = cell.getParagraphs().get(0);
            XWPFRun run = p.createRun();
            run.setText(values[i]);
            run.setBold(bold);
            run.setFontSize(10);
        }
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }
}
