package com.librobot.reports;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * REST controller serving downloadable Word (.docx) audit reports
 * at GET /api/v1/audit-sessions/{id}/report.docx.
 */
@RestController
@RequestMapping("/api/v1/audit-sessions")
@Tag(name = "Reports", description = "Downloadable Word (.docx) audit reports")
public class ReportController {

    private static final MediaType DOCX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    );

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/{id}/report.docx")
    @Operation(summary = "Download Word audit report", description = "Generates a .docx report matching legacy sections: header, metadata, summary, missing books grouped by shelf, and misplaced/unknown books.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Word report generated"),
            @ApiResponse(responseCode = "404", description = "Audit session not found")
    })
    public ResponseEntity<byte[]> downloadWordReport(@PathVariable String id) throws IOException {
        byte[] docx = reportService.generateWordReport(id);
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String filename = "LibroBot_Report_" + timestamp + ".docx";

        return ResponseEntity.ok()
                .contentType(DOCX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(docx);
    }
}
