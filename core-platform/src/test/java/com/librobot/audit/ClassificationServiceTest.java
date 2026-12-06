package com.librobot.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Characterization tests for ClassificationService loaded directly from
 * samples/fixtures/audit_fixtures.json (ADR 0003 D1-D4 + legacy build_status parity).
 * Pure JUnit 5 tests with zero Spring context or Docker dependency.
 */
class ClassificationServiceTest {

    private final ClassificationService classificationService = new ClassificationService();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private JsonNode loadFixtures() throws IOException {
        Path fromCorePlatform = Paths.get("..", "samples", "fixtures", "audit_fixtures.json");
        Path fromRepoRoot = Paths.get("samples", "fixtures", "audit_fixtures.json");
        Path fixturePath = Files.exists(fromCorePlatform) ? fromCorePlatform : fromRepoRoot;
        assertThat(fixturePath)
                .as("Fixture file audit_fixtures.json must exist")
                .exists();
        return objectMapper.readTree(Files.readString(fixturePath));
    }

    private List<CatalogBook> parseCatalog(JsonNode root) {
        List<CatalogBook> catalog = new ArrayList<>();
        for (JsonNode node : root.get("sample_books_catalog")) {
            catalog.add(new CatalogBook(
                    node.get("barcode").asString(),
                    node.get("name").asString(),
                    node.get("author").asString(),
                    node.get("department").asString(),
                    node.get("status").asString(),
                    node.get("shelf").asString()
            ));
        }
        return catalog;
    }

    private List<String> toStringList(JsonNode arrayNode) {
        List<String> items = new ArrayList<>();
        for (JsonNode item : arrayNode) {
            items.add(item.asString());
        }
        return items;
    }

    @TestFactory
    @DisplayName("All scenarios in samples/fixtures/audit_fixtures.json match legacy build_status() + D1-D4")
    Stream<DynamicTest> shouldMatchAllCharacterizationScenarios() throws IOException {
        JsonNode root = loadFixtures();
        List<CatalogBook> catalog = parseCatalog(root);
        List<DynamicTest> tests = new ArrayList<>();

        for (JsonNode scenario : root.get("test_scenarios")) {
            String scenarioId = scenario.get("scenario_id").asString();
            String name = scenario.get("name").asString();

            tests.add(DynamicTest.dynamicTest(scenarioId + ": " + name, () -> {
                JsonNode input = scenario.get("input");
                String targetShelf = input.get("target_shelf").isNull()
                        ? null
                        : input.get("target_shelf").asString();
                List<String> scannedEvents = toStringList(input.get("scanned_events"));

                ClassificationResult result = classificationService.classify(
                        catalog,
                        targetShelf,
                        scannedEvents
                );

                JsonNode expected = scenario.get("expected_classification");
                List<String> expectedAvailable = toStringList(expected.get("available"));
                List<String> expectedMissing = toStringList(expected.get("missing"));
                List<String> expectedSafelyIssued = toStringList(expected.get("safely_issued"));

                assertThat(result.available().stream().map(CatalogBook::barcode).toList())
                        .as(scenarioId + " -> available")
                        .containsExactlyInAnyOrderElementsOf(expectedAvailable);

                assertThat(result.missing().stream().map(CatalogBook::barcode).toList())
                        .as(scenarioId + " -> missing")
                        .containsExactlyInAnyOrderElementsOf(expectedMissing);

                assertThat(result.safelyIssued().stream().map(CatalogBook::barcode).toList())
                        .as(scenarioId + " -> safely_issued")
                        .containsExactlyInAnyOrderElementsOf(expectedSafelyIssued);

                JsonNode expectedMisplacedNodes = expected.get("misplaced");
                assertThat(result.misplaced())
                        .as(scenarioId + " -> misplaced size")
                        .hasSize(expectedMisplacedNodes.size());

                for (JsonNode expMisplaced : expectedMisplacedNodes) {
                    String expBarcode = expMisplaced.get("barcode").asString();
                    MisplacedBookItem actual = result.misplaced().stream()
                            .filter(m -> m.barcode().equals(expBarcode))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError(
                                    scenarioId + ": expected misplaced barcode " + expBarcode + " not found"));

                    if (expMisplaced.has("name")) {
                        assertThat(actual.title()).isEqualTo(expMisplaced.get("name").asString());
                    }
                    if (expMisplaced.has("author")) {
                        assertThat(actual.author()).isEqualTo(expMisplaced.get("author").asString());
                    }
                    assertThat(actual.registeredShelf()).isEqualTo(expMisplaced.get("shelf").asString());
                    assertThat(actual.foundOnShelf()).isEqualTo(expMisplaced.get("found_on_shelf").asString());
                }

                // Verify per-scan ScanEvent classification when specified (D2 UNKNOWN vs AVAILABLE/MISPLACED)
                if (scenario.has("expected_scan_classifications")) {
                    JsonNode scanClassifications = scenario.get("expected_scan_classifications");
                    scanClassifications.properties().forEach(entry -> {
                        AuditClassification expectedClass = AuditClassification.valueOf(entry.getValue().asString());
                        AuditClassification actualClass = classificationService.classifyScanEvent(
                                catalog, targetShelf, entry.getKey()
                        );
                        assertThat(actualClass)
                                .as(scenarioId + " -> scan event classification for " + entry.getKey())
                                .isEqualTo(expectedClass);
                    });
                }
            }));
        }

        return tests.stream();
    }

    @Test
    @DisplayName("D4: Recomputing classification when targetShelf differs uses fixed session shelf")
    void shouldRecomputeListsPurelyWithoutMutatingCatalog() throws IOException {
        List<CatalogBook> catalog = parseCatalog(loadFixtures());
        Set<String> scanned = Set.of("CS-101", "EC-201");

        ClassificationResult c1Result = classificationService.classify(catalog, "C1", scanned);
        assertThat(c1Result.available().stream().map(CatalogBook::barcode)).containsExactly("CS-101");
        assertThat(c1Result.misplaced().stream().map(MisplacedBookItem::barcode)).containsExactly("EC-201");

        ClassificationResult wholeLibraryResult = classificationService.classify(catalog, null, scanned);
        assertThat(wholeLibraryResult.available().stream().map(CatalogBook::barcode))
                .containsExactlyInAnyOrder("CS-101", "EC-201");
        assertThat(wholeLibraryResult.misplaced()).isEmpty();
    }
}
