package com.librobot.audit;

import com.librobot.audit.dto.CreateAuditSessionRequest;
import com.librobot.audit.dto.ScanEventRequest;
import com.librobot.common.TenantContext;
import com.librobot.inventory.Book;
import com.librobot.inventory.BookRepository;
import com.librobot.inventory.BookStatus;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for AuditSessionController and ScanEventController
 * backed by a real MySQL 8.0 Testcontainer (Testcontainers 2.x).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class AuditControllerIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.0")
            .withDatabaseName("librobot_audit_it")
            .withUsername("testuser")
            .withPassword("testpass");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private AuditSessionRepository auditSessionRepository;

    @Autowired
    private ScanEventRepository scanEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode fixtures;

    @BeforeEach
    void setUp() throws Exception {
        TenantContext.clear();
        scanEventRepository.deleteAll();
        auditSessionRepository.deleteAll();
        bookRepository.deleteAll();

        Path fromCorePlatform = Paths.get("..", "samples", "fixtures", "audit_fixtures.json");
        Path fromRepoRoot = Paths.get("samples", "fixtures", "audit_fixtures.json");
        Path fixturePath = Files.exists(fromCorePlatform) ? fromCorePlatform : fromRepoRoot;
        fixtures = objectMapper.readTree(Files.readString(fixturePath));

        for (JsonNode node : fixtures.get("sample_books_catalog")) {
            String rawStatus = node.get("status").asString().trim();
            BookStatus status = "issued".equalsIgnoreCase(rawStatus) ? BookStatus.ISSUED : BookStatus.AVAILABLE;
            bookRepository.save(new Book(
                    TenantContext.DEFAULT_TENANT_ID,
                    node.get("barcode").asString(),
                    node.get("name").asString(),
                    node.get("author").asString(),
                    node.get("department").asString(),
                    status,
                    node.get("shelf").asString()
            ));
        }
    }

    private String createSession(String targetShelf) throws Exception {
        CreateAuditSessionRequest req = new CreateAuditSessionRequest(targetShelf, "tester", "camera-0");
        MvcResult result = mockMvc.perform(post("/api/v1/audit-sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asString();
    }

    private List<String> toStringList(JsonNode arrayNode) {
        List<String> list = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            list.add(node.asString());
        }
        return list;
    }

    private List<String> extractBarcodes(JsonNode arrayNode) {
        List<String> list = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            list.add(node.get("barcode").asString());
        }
        return list;
    }

    @Test
    @DisplayName("Replays all 9 scenarios from audit_fixtures.json through HTTP endpoints")
    void shouldReplayAllFixtureScenariosThroughHttpEndpoints() throws Exception {
        for (JsonNode scenario : fixtures.get("test_scenarios")) {
            String scenarioId = scenario.get("scenario_id").asString();
            JsonNode input = scenario.get("input");
            String targetShelf = input.get("target_shelf").isNull() ? null : input.get("target_shelf").asString();

            String sessionId = createSession(targetShelf);

            for (JsonNode barcodeNode : input.get("scanned_events")) {
                ScanEventRequest scan = new ScanEventRequest(
                        UUID.randomUUID().toString(),
                        sessionId,
                        barcodeNode.asString(),
                        "CODE128",
                        0.98,
                        Instant.now(),
                        "camera-0",
                        null,
                        null
                );
                mockMvc.perform(post("/api/v1/internal/scan-events")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(scan)))
                        .andExpect(status().isAccepted());
            }

            MvcResult summaryRes = mockMvc.perform(get("/api/v1/audit-sessions/{id}/summary", sessionId))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode summary = objectMapper.readTree(summaryRes.getResponse().getContentAsString());
            JsonNode expected = scenario.get("expected_classification");

            assertThat(extractBarcodes(summary.get("available")))
                    .as(scenarioId + " available")
                    .containsExactlyInAnyOrderElementsOf(toStringList(expected.get("available")));
            assertThat(extractBarcodes(summary.get("missing")))
                    .as(scenarioId + " missing")
                    .containsExactlyInAnyOrderElementsOf(toStringList(expected.get("missing")));
            assertThat(extractBarcodes(summary.get("safelyIssued")))
                    .as(scenarioId + " safelyIssued")
                    .containsExactlyInAnyOrderElementsOf(toStringList(expected.get("safely_issued")));
            assertThat(extractBarcodes(summary.get("misplaced")))
                    .as(scenarioId + " misplaced")
                    .containsExactlyInAnyOrderElementsOf(extractBarcodes(expected.get("misplaced")));

            // Verify individual list endpoints match summary
            MvcResult foundRes = mockMvc.perform(get("/api/v1/audit-sessions/{id}/found", sessionId))
                    .andExpect(status().isOk()).andReturn();
            assertThat(extractBarcodes(objectMapper.readTree(foundRes.getResponse().getContentAsString())))
                    .containsExactlyInAnyOrderElementsOf(toStringList(expected.get("available")));

            MvcResult missingRes = mockMvc.perform(get("/api/v1/audit-sessions/{id}/missing", sessionId))
                    .andExpect(status().isOk()).andReturn();
            assertThat(extractBarcodes(objectMapper.readTree(missingRes.getResponse().getContentAsString())))
                    .containsExactlyInAnyOrderElementsOf(toStringList(expected.get("missing")));

            MvcResult misplacedRes = mockMvc.perform(get("/api/v1/audit-sessions/{id}/misplaced", sessionId))
                    .andExpect(status().isOk()).andReturn();
            assertThat(extractBarcodes(objectMapper.readTree(misplacedRes.getResponse().getContentAsString())))
                    .containsExactlyInAnyOrderElementsOf(extractBarcodes(expected.get("misplaced")));
        }
    }

    @Test
    @DisplayName("Duplicate eventId is idempotent and duplicate barcode with new eventId keeps audit trail")
    void shouldHandleDuplicateEventIdAndDuplicateBarcode() throws Exception {
        String sessionId = createSession("C1");
        String eventId = UUID.randomUUID().toString();

        ScanEventRequest first = new ScanEventRequest(
                eventId, sessionId, "CS-101", "CODE128", 0.99, Instant.now(), "camera-0", null, null
        );
        mockMvc.perform(post("/api/v1/internal/scan-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(first)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.duplicateEvent", is(false)))
                .andExpect(jsonPath("$.newBarcode", is(true)))
                .andExpect(jsonPath("$.duplicateBarcode", is(false)));

        // Same eventId retried -> idempotent, total events still 1
        mockMvc.perform(post("/api/v1/internal/scan-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(first)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.duplicateEvent", is(true)))
                .andExpect(jsonPath("$.newBarcode", is(false)))
                .andExpect(jsonPath("$.duplicateBarcode", is(true)));

        assertThat(scanEventRepository.countByTenantIdAndSessionId(TenantContext.DEFAULT_TENANT_ID, sessionId))
                .isEqualTo(1L);

        // New eventId with same barcode -> stored in audit trail, marked duplicateBarcode=true
        ScanEventRequest repeatBarcode = new ScanEventRequest(
                UUID.randomUUID().toString(), sessionId, "CS-101", "CODE128", 0.97, Instant.now(), "camera-0", null, null
        );
        mockMvc.perform(post("/api/v1/internal/scan-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(repeatBarcode)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.duplicateEvent", is(false)))
                .andExpect(jsonPath("$.newBarcode", is(false)))
                .andExpect(jsonPath("$.duplicateBarcode", is(true)));

        mockMvc.perform(get("/api/v1/audit-sessions/{id}", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEvents", is(2)))
                .andExpect(jsonPath("$.uniqueBarcodes", is(1)));
    }

    @Test
    @DisplayName("Closed session rejects new scan events with 409 Problem Details; unknown session returns 404")
    void shouldRejectClosedAndUnknownSessions() throws Exception {
        String sessionId = createSession("C1");

        mockMvc.perform(post("/api/v1/audit-sessions/{id}/close", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CLOSED")))
                .andExpect(jsonPath("$.endedAt", notNullValue()));

        ScanEventRequest closedScan = new ScanEventRequest(
                UUID.randomUUID().toString(), sessionId, "CS-101", "CODE128", 0.95, Instant.now(), "camera-0", null, null
        );
        mockMvc.perform(post("/api/v1/internal/scan-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(closedScan)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title", is("Invalid State")))
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.stackTrace").doesNotExist());

        ScanEventRequest unknownScan = new ScanEventRequest(
                UUID.randomUUID().toString(), "does-not-exist", "CS-101", "CODE128", 0.95, Instant.now(), "camera-0", null, null
        );
        mockMvc.perform(post("/api/v1/internal/scan-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownScan)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title", is("Resource Not Found")))
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.stackTrace").doesNotExist());
    }

    @Test
    @DisplayName("Reset clears scan events for the session while keeping fixed targetShelf")
    void shouldResetSessionScanEvents() throws Exception {
        String sessionId = createSession("C1");

        ScanEventRequest scan = new ScanEventRequest(
                UUID.randomUUID().toString(), sessionId, "CS-101", "CODE128", 0.99, Instant.now(), "camera-0", null, null
        );
        mockMvc.perform(post("/api/v1/internal/scan-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scan)))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/api/v1/audit-sessions/{id}/reset", sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targetShelf", is("C1")))
                .andExpect(jsonPath("$.totalEvents", is(0)))
                .andExpect(jsonPath("$.uniqueBarcodes", is(0)));

        assertThat(scanEventRepository.countByTenantIdAndSessionId(TenantContext.DEFAULT_TENANT_ID, sessionId))
                .isZero();
    }

    @Test
    @DisplayName("Concurrent ingestion of the same eventId persists exactly one row with all 202 responses")
    void shouldHandleConcurrentDuplicateEventIngestion() throws Exception {
        String sessionId = createSession("C1");
        String sharedEventId = UUID.randomUUID().toString();
        String payload = objectMapper.writeValueAsString(new ScanEventRequest(
                sharedEventId, sessionId, "CS-101", "CODE128", 0.98, Instant.now(), "camera-0", null, null
        ));

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                startLatch.await();
                return mockMvc.perform(post("/api/v1/internal/scan-events")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            }));
        }

        startLatch.countDown();
        for (Future<Integer> future : futures) {
            assertThat(future.get(15, TimeUnit.SECONDS)).isEqualTo(202);
        }
        executor.shutdown();

        assertThat(scanEventRepository.countByTenantIdAndSessionId(TenantContext.DEFAULT_TENANT_ID, sessionId))
                .isEqualTo(1L);
    }
}
