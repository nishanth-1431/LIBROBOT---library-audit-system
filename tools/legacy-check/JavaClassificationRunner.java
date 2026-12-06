import com.librobot.audit.CatalogBook;
import com.librobot.audit.ClassificationResult;
import com.librobot.audit.ClassificationService;
import com.librobot.audit.MisplacedBookItem;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight standalone runner that invokes pure Java ClassificationService
 * on scenario inputs exported from samples/fixtures/audit_fixtures.json and prints JSON.
 */
public class JavaClassificationRunner {

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("Usage: JavaClassificationRunner <input.tsv>");
            System.exit(2);
        }

        List<String> lines = Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8);
        List<CatalogBook> catalog = new ArrayList<>();
        List<String[]> scenarios = new ArrayList<>();

        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split("\t", -1);
            if ("BOOK".equals(parts[0])) {
                catalog.add(new CatalogBook(
                        unescape(parts[1]),
                        unescape(parts[2]),
                        unescape(parts[3]),
                        unescape(parts[4]),
                        unescape(parts[5]),
                        unescape(parts[6])
                ));
            } else if ("SCENARIO".equals(parts[0])) {
                scenarios.add(parts);
            }
        }

        ClassificationService service = new ClassificationService();
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        for (int i = 0; i < scenarios.size(); i++) {
            String[] sc = scenarios.get(i);
            String scenarioId = unescape(sc[1]);
            String targetShelf = "<NULL>".equals(sc[2]) ? null : unescape(sc[2]);
            List<String> scanned = new ArrayList<>();
            if (!sc[3].isEmpty()) {
                for (String b : sc[3].split(",", -1)) {
                    scanned.add(unescape(b));
                }
            }

            ClassificationResult res = service.classify(catalog, targetShelf, scanned);
            json.append("  ").append(q(scenarioId)).append(": {\n");
            json.append("    \"target_shelf\": ").append(res.targetShelf() == null ? "null" : q(res.targetShelf())).append(",\n");
            json.append("    \"available\": ").append(bookBarcodeArray(res.available())).append(",\n");
            json.append("    \"missing\": ").append(bookBarcodeArray(res.missing())).append(",\n");
            json.append("    \"safely_issued\": ").append(bookBarcodeArray(res.safelyIssued())).append(",\n");
            json.append("    \"misplaced\": ").append(misplacedArray(res.misplaced())).append("\n");
            json.append("  }").append(i + 1 < scenarios.size() ? "," : "").append("\n");
        }
        json.append("}\n");
        System.out.print(json);
    }

    private static String bookBarcodeArray(List<CatalogBook> books) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < books.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(q(books.get(i).barcode()));
        }
        return sb.append("]").toString();
    }

    private static String misplacedArray(List<MisplacedBookItem> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            MisplacedBookItem item = items.get(i);
            if (i > 0) sb.append(", ");
            sb.append("{")
                    .append("\"barcode\": ").append(q(item.barcode())).append(", ")
                    .append("\"name\": ").append(q(item.title())).append(", ")
                    .append("\"author\": ").append(q(item.author())).append(", ")
                    .append("\"department\": ").append(q(item.department())).append(", ")
                    .append("\"shelf\": ").append(q(item.registeredShelf())).append(", ")
                    .append("\"found_on_shelf\": ").append(q(item.foundOnShelf()))
                    .append("}");
        }
        return sb.append("]").toString();
    }

    private static String unescape(String s) {
        return s.replace("\\t", "\t").replace("\\n", "\n").replace("\\\\", "\\");
    }

    private static String q(String s) {
        if (s == null) return "null";
        String escaped = s.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + escaped + "\"";
    }
}
