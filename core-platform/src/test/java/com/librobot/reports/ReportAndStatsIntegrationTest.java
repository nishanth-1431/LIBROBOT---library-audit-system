package com.librobot.reports;

import com.librobot.audit.AuditSessionRepository;
import com.librobot.audit.ScanEventRepository;
import com.librobot.audit.dto.CreateAuditSessionRequest;
import com.librobot.audit.dto.ScanEventRequest;
import com.librobot.common.TenantContext;
import com.librobot.inventory.BookRepository;
import com.librobot.inventory.BookStatus;
import com.librobot.inventory.ShelfRepository;
import com.librobot.inventory.dto.CreateBookRequest;
import com.librobot.inventory.dto.UpdateShelfMapRequest;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Full Phase 1 end-to-end flow: shelves -> books -> audit session -> scan ingestion ->
 * stats overview -> downloadable Word (.docx) audit report.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class ReportAndStatsIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.0")
            .withDatabaseName("librobot_reports_it")
            .withUsername("testuser")
            .withPassword("testpass");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ScanEventRepository scanEventRepository;

    @Autowired
    private AuditSessionRepository auditSessionRepository;

    @Autowired
    private ShelfRepository shelfRepository;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        scanEventRepository.deleteAll();
        auditSessionRepository.deleteAll();
        shelfRepository.deleteAll();
        bookRepository.deleteAll();
    }

    @Test
    @DisplayName("Full Phase 1 flow returns accurate overview stats and valid .docx audit report")
    void fullPhase1Flow_StatsAndWordReport() throws Exception {
        // 1. Configure shelf map
        Map<String, String> shelfMap = new LinkedHashMap<>();
        shelfMap.put("Computer Science", "C1");
        shelfMap.put("Electronics", "F1");
        mockMvc.perform(put("/api/v1/shelves")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateShelfMapRequest(shelfMap))))
                .andExpect(status().isOk());

        // 2. Seed catalog books
        mockMvc.perform(post("/api/v1/books").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateBookRequest("CS-1", "CLRS", "Cormen", "Computer Science", BookStatus.AVAILABLE, "C1"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/books").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateBookRequest("CS-2", "Clean Code", "Martin", "Computer Science", BookStatus.AVAILABLE, "C1"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/books").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateBookRequest("EC-1", "Circuits", "Sedra", "Electronics", BookStatus.AVAILABLE, "F1"))))
                .andExpect(status().isCreated());

        // 3. Create audit session for C1
        MvcResult sessionRes = mockMvc.perform(post("/api/v1/audit-sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAuditSessionRequest("C1", "Nishanth", "camera-0"))))
                .andExpect(status().isCreated())
                .andReturn();
        String sessionId = objectMapper.readTree(sessionRes.getResponse().getContentAsString()).get("id").asString();

        // 4. Scan CS-1 (available), EC-1 (misplaced), and UNKNOWN-9 (unknown -> misplaced per D2)
        for (String bc : List.of("CS-1", "EC-1", "UNKNOWN-9")) {
            mockMvc.perform(post("/api/v1/internal/scan-events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ScanEventRequest(
                                    UUID.randomUUID().toString(), sessionId, bc, "CODE128", 0.99, Instant.now(), "camera-0", null, null
                            ))))
                    .andExpect(status().isAccepted());
        }

        // 5. Verify /api/v1/stats/overview
        mockMvc.perform(get("/api/v1/stats/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalBooks", is(3)))
                .andExpect(jsonPath("$.availableBooks", is(3)))
                .andExpect(jsonPath("$.totalShelves", is(2)))
                .andExpect(jsonPath("$.activeSessions", is(1)))
                .andExpect(jsonPath("$.totalScanEvents", is(3)))
                .andExpect(jsonPath("$.criticalFlags.latestSessionId", is(sessionId)))
                .andExpect(jsonPath("$.criticalFlags.missingCount", is(1)))
                .andExpect(jsonPath("$.criticalFlags.misplacedCount", is(2)))
                .andExpect(jsonPath("$.criticalFlags.unknownBarcodeCount", is(1)));

        // 6. Download and parse .docx report
        MvcResult reportRes = mockMvc.perform(get("/api/v1/audit-sessions/{id}/report.docx", sessionId))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("wordprocessingml.document")))
                .andExpect(header().string("Content-Disposition", containsString(".docx")))
                .andReturn();

        byte[] docxBytes = reportRes.getResponse().getContentAsByteArray();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<String> paragraphs = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(paragraphs).contains(
                    "Libro-Bot Audit Report",
                    "Scan Operator: Nishanth",
                    "Target Shelf: C1",
                    "Found (Available): 1",
                    "Missing: 1",
                    "Misplaced (Wrong Shelf): 2"
            );
            assertThat(doc.getTables()).hasSize(2);
        }
    }
}
