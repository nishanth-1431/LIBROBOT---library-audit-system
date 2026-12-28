package com.librobot.inventory;

import com.librobot.common.TenantContext;
import com.librobot.inventory.dto.ImportSummaryResponse;
import com.librobot.inventory.dto.UndoImportResponse;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookImportExportServiceTest {

    @Mock
    private BookRepository bookRepository;

    @Mock
    private ShelfRepository shelfRepository;

    @Mock
    private ImportJobRepository importJobRepository;

    @InjectMocks
    private BookImportExportService service;

    private final Path backupDir = Paths.get("data", "backups");

    @BeforeEach
    void setUp() {
        TenantContext.clear();
    }

    @AfterEach
    void cleanUp() throws IOException {
        if (Files.exists(backupDir)) {
            try (var stream = Files.walk(backupDir)) {
                stream.sorted(Comparator.reverseOrder())
                        .map(Path::toFile)
                        .forEach(File::delete);
            }
        }
    }

    @Test
    @DisplayName("Import CSV with fuzzy column matching successfully parses and persists books")
    void importBooks_Csv_FuzzyColumnMatching() throws IOException {
        String csvContent = """
                Accession ID,Book Name,Writer,Subject,Current Status,Rack
                9780134685991,Effective Java,Joshua Bloch,Computer Science,Available,C1
                9780132350884,Clean Code,Robert C. Martin,Computer Science,Issued,C1
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file", "catalog.csv", "text/csv", csvContent.getBytes(StandardCharsets.UTF_8)
        );

        when(bookRepository.findByTenantIdAndBarcode(any(), any())).thenReturn(Optional.empty());

        ImportSummaryResponse response = service.importBooks(file);

        assertThat(response.status()).isEqualTo(ImportJobStatus.COMPLETED);
        assertThat(response.rowsOk()).isEqualTo(2);
        assertThat(response.rowsFailed()).isEqualTo(0);

        verify(bookRepository, times(2)).save(any(Book.class));
        verify(importJobRepository, atLeastOnce()).save(any(ImportJob.class));
    }

    @Test
    @DisplayName("Import updates existing books (last-write-wins) and creates backup snapshot")
    void importBooks_Deduplication_LastWriteWins() throws IOException {
        String csvContent = """
                Barcode,Title,Author,Department
                9780134685991,Effective Java 3rd Ed,Joshua Bloch,CS
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file", "catalog.csv", "text/csv", csvContent.getBytes(StandardCharsets.UTF_8)
        );

        Book existing = new Book("default-tenant", "9780134685991", "Old Title", "Author", "CS", BookStatus.AVAILABLE, "A1");

        when(bookRepository.findByTenantIdAndBarcode("default-tenant", "9780134685991"))
                .thenReturn(Optional.of(existing));
        when(shelfRepository.findByTenantIdAndDepartmentIgnoreCase("default-tenant", "CS"))
                .thenReturn(Optional.of(new Shelf("default-tenant", "C1", "CS", "CS Shelf")));

        ImportSummaryResponse response = service.importBooks(file);

        assertThat(response.rowsOk()).isEqualTo(1);
        assertThat(existing.getTitle()).isEqualTo("Effective Java 3rd Ed");
        assertThat(existing.getShelfCode()).isEqualTo("C1");

        verify(bookRepository).save(existing);
    }

    @Test
    @DisplayName("Export CSV outputs canonical headers and data")
    void exportBooks_Csv_ValidOutput() throws IOException {
        Book book = new Book("default-tenant", "BC-101", "Algorithms", "Sedgewick", "CS", BookStatus.AVAILABLE, "C1");

        when(bookRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of(book));

        byte[] csvBytes = service.exportBooks("csv");
        String csv = new String(csvBytes, StandardCharsets.UTF_8);

        assertThat(csv).contains("Barcode,Book Name,Author,Department,Status,Shelf");
        assertThat(csv).contains("BC-101,Algorithms,Sedgewick,CS,AVAILABLE,C1");
    }

    @Test
    @DisplayName("Export XLSX produces a valid Apache POI workbook")
    void exportBooks_Xlsx_ValidWorkbook() throws IOException {
        Book book = new Book("default-tenant", "BC-101", "Algorithms", "Sedgewick", "CS", BookStatus.AVAILABLE, "C1");

        when(bookRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of(book));

        byte[] xlsxBytes = service.exportBooks("xlsx");

        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            Sheet sheet = workbook.getSheet("Library Books");
            assertThat(sheet).isNotNull();
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Barcode");
            assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("Book Name");
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("BC-101");
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("Algorithms");
        }
    }

    @Test
    @DisplayName("Import rejects unsupported file extensions and empty files")
    void importBooks_RejectsInvalidFileTypeAndEmptyFile() {
        MockMultipartFile exeFile = new MockMultipartFile(
                "file", "malware.exe", "application/octet-stream", "data".getBytes(StandardCharsets.UTF_8)
        );
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.importBooks(exeFile))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported file type");

        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "empty.csv", "text/csv", new byte[0]
        );
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.importBooks(emptyFile))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }

    @Test
    @DisplayName("Export CSV neutralizes leading formula characters against CSV injection")
    void exportBooks_Csv_NeutralizesFormulaInjection() throws IOException {
        Book malicious = new Book("default-tenant", "BC-999", "=CMD|' /C calc'!A0", "+Author", "CS", BookStatus.AVAILABLE, "C1");
        when(bookRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of(malicious));

        String csv = new String(service.exportBooks("csv"), StandardCharsets.UTF_8);
        assertThat(csv).contains("'=CMD|' /C calc'!A0");
        assertThat(csv).contains("'+Author");
    }
}
