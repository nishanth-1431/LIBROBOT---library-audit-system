package com.librobot.inventory;

import com.librobot.common.ResourceNotFoundException;
import com.librobot.common.TenantContext;
import com.librobot.inventory.dto.ImportJobResponse;
import com.librobot.inventory.dto.ImportSummaryResponse;
import com.librobot.inventory.dto.UndoImportResponse;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;

/**
 * Service managing inventory catalog import and export.
 * Implements fuzzy column auto-matching, last-write-wins deduplication,
 * backup snapshots, undo capability, and Apache POI / Commons CSV streaming.
 */
@Service
public class BookImportExportService {

    private static final String DEFAULT_SHELF = "A1";
    private static final long MAX_FILE_SIZE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".xlsx", ".xls", ".csv");
    private static final Path BACKUP_DIR = Paths.get("data", "backups");

    private final BookRepository bookRepository;
    private final ShelfRepository shelfRepository;
    private final ImportJobRepository importJobRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public BookImportExportService(
            BookRepository bookRepository,
            ShelfRepository shelfRepository,
            ImportJobRepository importJobRepository
    ) {
        this.bookRepository = bookRepository;
        this.shelfRepository = shelfRepository;
        this.importJobRepository = importJobRepository;
    }

    @Transactional
    public ImportSummaryResponse importBooks(MultipartFile file) throws IOException {
        validateUpload(file);
        String tenantId = TenantContext.getTenantId();
        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "import_file";
        String jobId = UUID.randomUUID().toString();

        ImportJob importJob = new ImportJob(jobId, tenantId, originalFilename);
        importJobRepository.save(importJob);

        List<ParsedBookRow> rows = parseFile(file);

        List<BookSnapshot> previousSnapshots = new ArrayList<>();
        List<String> createdBarcodes = new ArrayList<>();
        int rowsOk = 0;
        int rowsFailed = 0;

        for (ParsedBookRow row : rows) {
            if (row.barcode == null || row.barcode.isBlank()) {
                rowsFailed++;
                continue;
            }

            String barcode = cleanBarcode(row.barcode);
            if (barcode.isBlank()) {
                rowsFailed++;
                continue;
            }

            String department = (row.department != null && !row.department.isBlank())
                    ? row.department.trim() : "General";
            String title = (row.title != null && !row.title.isBlank())
                    ? row.title.trim() : "Unknown Book";
            String author = (row.author != null && !row.author.isBlank())
                    ? row.author.trim() : "Unknown Author";

            BookStatus status = BookStatus.AVAILABLE;
            if (row.status != null && row.status.trim().equalsIgnoreCase("issued")) {
                status = BookStatus.ISSUED;
            }

            String shelfCode = resolveShelf(tenantId, department, row.shelfCode);

            Optional<Book> existingOpt = bookRepository.findByTenantIdAndBarcode(tenantId, barcode);
            if (existingOpt.isPresent()) {
                Book existing = existingOpt.get();
                previousSnapshots.add(new BookSnapshot(
                        existing.getBarcode(),
                        existing.getTitle(),
                        existing.getAuthor(),
                        existing.getDepartment(),
                        existing.getStatus(),
                        existing.getShelfCode()
                ));

                existing.setTitle(title);
                existing.setAuthor(author);
                existing.setDepartment(department);
                existing.setStatus(status);
                existing.setShelfCode(shelfCode);
                existing.setUpdatedAt(Instant.now());
                bookRepository.save(existing);
            } else {
                createdBarcodes.add(barcode);
                Book newBook = new Book(tenantId, barcode, title, author, department, status, shelfCode);
                bookRepository.save(newBook);
            }

            rowsOk++;
        }

        // Save backup snapshot to disk for undo capability
        String backupRef = saveBackupSnapshot(jobId, previousSnapshots, createdBarcodes);

        importJob.setRowsOk(rowsOk);
        importJob.setRowsFailed(rowsFailed);
        importJob.setStatus(ImportJobStatus.COMPLETED);
        importJob.setBackupRef(backupRef);
        importJob.setUpdatedAt(Instant.now());
        importJobRepository.save(importJob);

        return new ImportSummaryResponse(
                jobId,
                originalFilename,
                ImportJobStatus.COMPLETED,
                rows.size(),
                rowsOk,
                rowsFailed,
                String.format("Import completed: %d succeeded, %d failed", rowsOk, rowsFailed)
        );
    }

    @Transactional
    public UndoImportResponse undoLatestImport() throws IOException {
        String tenantId = TenantContext.getTenantId();
        ImportJob latestJob = importJobRepository.findTopByTenantIdOrderByCreatedAtDesc(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("No previous import job found to undo for tenant: " + tenantId));

        if (latestJob.getStatus() == ImportJobStatus.UNDONE) {
            throw new IllegalStateException("Latest import job " + latestJob.getId() + " has already been undone");
        }

        return undoImportJob(latestJob);
    }

    @Transactional
    public UndoImportResponse undoImportJobById(String jobId) throws IOException {
        String tenantId = TenantContext.getTenantId();
        ImportJob job = importJobRepository.findByIdAndTenantId(jobId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Import job not found with id: " + jobId));

        if (job.getStatus() == ImportJobStatus.UNDONE) {
            throw new IllegalStateException("Import job " + jobId + " has already been undone");
        }

        return undoImportJob(job);
    }

    private UndoImportResponse undoImportJob(ImportJob job) throws IOException {
        String tenantId = job.getTenantId();
        String backupRef = job.getBackupRef();

        if (backupRef == null || backupRef.isBlank()) {
            throw new IllegalStateException("No backup snapshot available for import job: " + job.getId());
        }

        Path backupPath = Paths.get(backupRef);
        if (!Files.exists(backupPath)) {
            throw new FileNotFoundException("Backup snapshot file missing: " + backupRef);
        }

        BackupPayload payload = objectMapper.readValue(Files.readAllBytes(backupPath), BackupPayload.class);

        // 1. Delete newly created books
        int deletedCount = 0;
        if (payload.createdBarcodes != null && !payload.createdBarcodes.isEmpty()) {
            deletedCount = bookRepository.deleteByTenantIdAndBarcodeIn(tenantId, payload.createdBarcodes);
        }

        // 2. Restore overwritten books (re-create if deleted after import)
        int restoredCount = 0;
        if (payload.overwrittenSnapshots != null) {
            for (BookSnapshot snapshot : payload.overwrittenSnapshots) {
                Optional<Book> bookOpt = bookRepository.findByTenantIdAndBarcode(tenantId, snapshot.barcode());
                Book book = bookOpt.orElseGet(() -> new Book(
                        tenantId,
                        snapshot.barcode(),
                        snapshot.title(),
                        snapshot.author(),
                        snapshot.department(),
                        snapshot.status(),
                        snapshot.shelfCode()
                ));
                book.setTitle(snapshot.title());
                book.setAuthor(snapshot.author());
                book.setDepartment(snapshot.department());
                book.setStatus(snapshot.status());
                book.setShelfCode(snapshot.shelfCode());
                book.setUpdatedAt(Instant.now());
                bookRepository.save(book);
                restoredCount++;
            }
        }

        job.setStatus(ImportJobStatus.UNDONE);
        job.setUpdatedAt(Instant.now());
        importJobRepository.save(job);

        return new UndoImportResponse(
                job.getId(),
                restoredCount,
                deletedCount,
                String.format("Undo completed: restored %d updated books, deleted %d newly created books", restoredCount, deletedCount)
        );
    }

    @Transactional(readOnly = true)
    public List<ImportJobResponse> getImportJobs() {
        String tenantId = TenantContext.getTenantId();
        return importJobRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(job -> new ImportJobResponse(
                        job.getId(),
                        job.getFileName(),
                        job.getStatus(),
                        job.getRowsOk(),
                        job.getRowsFailed(),
                        job.getBackupRef(),
                        job.getCreatedAt()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public byte[] exportBooks(String format) throws IOException {
        String tenantId = TenantContext.getTenantId();
        List<Book> books = bookRepository.findAll((root, cq, cb) -> {
            cq.orderBy(cb.asc(root.get("shelfCode")), cb.asc(root.get("title")));
            return cb.equal(root.get("tenantId"), tenantId);
        });

        if ("csv".equalsIgnoreCase(format)) {
            return exportCsv(books);
        } else {
            return exportXlsx(books);
        }
    }

    private byte[] exportXlsx(List<Book> books) throws IOException {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Library Books");

            // Header styling
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());

            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.ROYAL_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            String[] headers = {"Barcode", "Book Name", "Author", "Department", "Status", "Shelf"};
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIdx = 1;
            for (Book book : books) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(book.getBarcode());
                row.createCell(1).setCellValue(book.getTitle());
                row.createCell(2).setCellValue(book.getAuthor() != null ? book.getAuthor() : "");
                row.createCell(3).setCellValue(book.getDepartment() != null ? book.getDepartment() : "");
                row.createCell(4).setCellValue(book.getStatus() != null ? book.getStatus().name() : "AVAILABLE");
                row.createCell(5).setCellValue(book.getShelfCode() != null ? book.getShelfCode() : "");
            }

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }

    private byte[] exportCsv(List<Book> books) throws IOException {
        try (StringWriter writer = new StringWriter();
             CSVPrinter csvPrinter = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("Barcode", "Book Name", "Author", "Department", "Status", "Shelf")
                     .build())) {

            for (Book book : books) {
                csvPrinter.printRecord(
                        sanitizeCsvCell(book.getBarcode()),
                        sanitizeCsvCell(book.getTitle()),
                        sanitizeCsvCell(book.getAuthor() != null ? book.getAuthor() : ""),
                        sanitizeCsvCell(book.getDepartment() != null ? book.getDepartment() : ""),
                        sanitizeCsvCell(book.getStatus() != null ? book.getStatus().name() : "AVAILABLE"),
                        sanitizeCsvCell(book.getShelfCode() != null ? book.getShelfCode() : "")
                );
            }
            csvPrinter.flush();
            return writer.toString().getBytes(StandardCharsets.UTF_8);
        }
    }

    private void validateUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file must not be empty");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("Uploaded file exceeds maximum allowed size of 10MB");
        }
        String originalFilename = file.getOriginalFilename();
        String lower = originalFilename != null ? originalFilename.toLowerCase(Locale.ROOT) : "";
        boolean allowed = ALLOWED_EXTENSIONS.stream().anyMatch(lower::endsWith);
        if (!allowed) {
            throw new IllegalArgumentException("Unsupported file type. Allowed formats: .xlsx, .xls, .csv");
        }
    }

    private static String sanitizeCsvCell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@') {
            return "'" + value;
        }
        return value;
    }

    private List<ParsedBookRow> parseFile(MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase(Locale.ROOT) : "";
        if (filename.endsWith(".csv")) {
            return parseCsv(file.getInputStream());
        } else {
            return parseExcel(file.getInputStream());
        }
    }

    private List<ParsedBookRow> parseExcel(InputStream is) throws IOException {
        List<ParsedBookRow> result = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(is)) {
            Sheet sheet = workbook.getSheetAt(0);
            if (sheet == null || sheet.getPhysicalNumberOfRows() == 0) {
                return result;
            }

            Row headerRow = sheet.getRow(0);
            if (headerRow == null) {
                return result;
            }

            ColumnIndices indices = resolveColumnIndices(headerRow);

            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;

                String barcode = getCellValue(row.getCell(indices.barcodeIdx));
                if (barcode == null || barcode.isBlank()) continue;

                String title = getCellValue(row.getCell(indices.titleIdx));
                String author = getCellValue(row.getCell(indices.authorIdx));
                String department = getCellValue(row.getCell(indices.departmentIdx));
                String status = getCellValue(row.getCell(indices.statusIdx));
                String shelfCode = getCellValue(row.getCell(indices.shelfIdx));

                result.add(new ParsedBookRow(barcode, title, author, department, status, shelfCode));
            }
        }
        return result;
    }

    private List<ParsedBookRow> parseCsv(InputStream is) throws IOException {
        List<ParsedBookRow> result = new ArrayList<>();
        try (Reader reader = new InputStreamReader(is, StandardCharsets.UTF_8);
             CSVParser parser = new CSVParser(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).build())) {

            Map<String, Integer> headerMap = parser.getHeaderMap();
            ColumnIndices indices = resolveCsvColumnIndices(headerMap);

            for (CSVRecord record : parser) {
                String barcode = indices.barcodeKey != null ? record.get(indices.barcodeKey) : null;
                if (barcode == null || barcode.isBlank()) continue;

                String title = indices.titleKey != null ? record.get(indices.titleKey) : null;
                String author = indices.authorKey != null ? record.get(indices.authorKey) : null;
                String department = indices.departmentKey != null ? record.get(indices.departmentKey) : null;
                String status = indices.statusKey != null ? record.get(indices.statusKey) : null;
                String shelfCode = indices.shelfKey != null ? record.get(indices.shelfKey) : null;

                result.add(new ParsedBookRow(barcode, title, author, department, status, shelfCode));
            }
        }
        return result;
    }

    /**
     * Fuzzy column auto-matching matching legacy prototype standardize_df() rules:
     * - Barcode: contains "barcode", "access", or "id"
     * - Title: contains "name", "book", or "title"
     * - Author: contains "author" or "writer"
     * - Department: contains "dept", "subject", "category", "class", or "department"
     * - Status: contains "status"
     * - Shelf: contains "shelf" or "rack"
     */
    private ColumnIndices resolveColumnIndices(Row headerRow) {
        ColumnIndices indices = new ColumnIndices();
        for (int c = 0; c < headerRow.getLastCellNum(); c++) {
            Cell cell = headerRow.getCell(c);
            String header = getCellValue(cell);
            if (header == null) continue;
            String h = header.trim().toLowerCase();

            if (indices.barcodeIdx == -1 && (h.contains("barcode") || h.contains("access") || h.contains("id"))) {
                indices.barcodeIdx = c;
            } else if (indices.titleIdx == -1 && (h.contains("name") || h.contains("book") || h.contains("title"))) {
                indices.titleIdx = c;
            } else if (indices.authorIdx == -1 && (h.contains("author") || h.contains("writer"))) {
                indices.authorIdx = c;
            } else if (indices.departmentIdx == -1 && (h.contains("dept") || h.contains("subject") || h.contains("category") || h.contains("class") || h.contains("department"))) {
                indices.departmentIdx = c;
            } else if (indices.statusIdx == -1 && h.contains("status")) {
                indices.statusIdx = c;
            } else if (indices.shelfIdx == -1 && (h.contains("shelf") || h.contains("rack"))) {
                indices.shelfIdx = c;
            }
        }
        return indices;
    }

    private ColumnIndices resolveCsvColumnIndices(Map<String, Integer> headerMap) {
        ColumnIndices indices = new ColumnIndices();
        for (String header : headerMap.keySet()) {
            if (header == null) continue;
            String h = header.trim().toLowerCase();

            if (indices.barcodeKey == null && (h.contains("barcode") || h.contains("access") || h.contains("id"))) {
                indices.barcodeKey = header;
            } else if (indices.titleKey == null && (h.contains("name") || h.contains("book") || h.contains("title"))) {
                indices.titleKey = header;
            } else if (indices.authorKey == null && (h.contains("author") || h.contains("writer"))) {
                indices.authorKey = header;
            } else if (indices.departmentKey == null && (h.contains("dept") || h.contains("subject") || h.contains("category") || h.contains("class") || h.contains("department"))) {
                indices.departmentKey = header;
            } else if (indices.statusKey == null && h.contains("status")) {
                indices.statusKey = header;
            } else if (indices.shelfKey == null && (h.contains("shelf") || h.contains("rack"))) {
                indices.shelfKey = header;
            }
        }
        return indices;
    }

    private String getCellValue(Cell cell) {
        if (cell == null) return null;
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> {
                double num = cell.getNumericCellValue();
                if (num == Math.floor(num)) {
                    yield String.valueOf((long) num);
                } else {
                    yield String.valueOf(num);
                }
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try {
                    yield cell.getStringCellValue();
                } catch (Exception e) {
                    yield String.valueOf(cell.getNumericCellValue());
                }
            }
            default -> null;
        };
    }

    private String cleanBarcode(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.endsWith(".0")) {
            trimmed = trimmed.substring(0, trimmed.length() - 2);
        }
        return trimmed.trim();
    }

    private String resolveShelf(String tenantId, String department, String explicitShelf) {
        if (explicitShelf != null && !explicitShelf.trim().isBlank() && !explicitShelf.trim().equalsIgnoreCase("nan")) {
            return explicitShelf.trim();
        }

        if (department != null && !department.isBlank()) {
            return shelfRepository.findByTenantIdAndDepartmentIgnoreCase(tenantId, department.trim())
                    .map(Shelf::getCode)
                    .orElse(DEFAULT_SHELF);
        }
        return DEFAULT_SHELF;
    }

    private String saveBackupSnapshot(
            String jobId,
            List<BookSnapshot> overwrittenSnapshots,
            List<String> createdBarcodes
    ) throws IOException {
        Files.createDirectories(BACKUP_DIR);
        Path backupFile = BACKUP_DIR.resolve("import_" + jobId + ".json");
        BackupPayload payload = new BackupPayload(jobId, overwrittenSnapshots, createdBarcodes);
        Files.write(backupFile, objectMapper.writeValueAsBytes(payload));
        return backupFile.toString();
    }

    private static class ColumnIndices {
        int barcodeIdx = -1;
        int titleIdx = -1;
        int authorIdx = -1;
        int departmentIdx = -1;
        int statusIdx = -1;
        int shelfIdx = -1;

        String barcodeKey;
        String titleKey;
        String authorKey;
        String departmentKey;
        String statusKey;
        String shelfKey;
    }

    private record ParsedBookRow(
            String barcode,
            String title,
            String author,
            String department,
            String status,
            String shelfCode
    ) {}

    public record BookSnapshot(
            String barcode,
            String title,
            String author,
            String department,
            BookStatus status,
            String shelfCode
    ) {}

    public record BackupPayload(
            String jobId,
            List<BookSnapshot> overwrittenSnapshots,
            List<String> createdBarcodes
    ) {}
}
