package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Before this existed, no endpoint anywhere served the actual bytes of an application document —
 * only metadata. These cases cover the single-file path and the bulk zip, mirroring
 * {@code EmployeeDocumentService.bulkDownloadAsZip}'s skip-and-warn behaviour for a missing or
 * not-owned document.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationDocumentServiceTest {

    @Mock
    private DocumentDataRepository documentRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private AuditLogService auditLogService;

    private ApplicationDocumentService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationDocumentService();
        ReflectionTestUtils.setField(service, "documentRepository", documentRepository);
        ReflectionTestUtils.setField(service, "storageService", storageService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
    }

    private Document document(String id, String applicationId, String filename, String storageKey) {
        Document document = new Document();
        document.setId(id);
        document.setApplicationId(applicationId);
        document.setType(DocumentType.CV);
        document.setFilename(filename);
        document.setUrl(storageKey);
        return document;
    }

    @Test
    @DisplayName("downloads the bytes of a document that belongs to the application")
    void downloadsOwnedDocument() throws IOException {
        Document document = document("doc-1", "app-1", "cv.pdf", "cvs/app-1/doc-1.pdf");
        when(documentRepository.findById("doc-1")).thenReturn(Optional.of(document));
        when(storageService.download("cvs/app-1/doc-1.pdf")).thenReturn("pdf-bytes".getBytes(StandardCharsets.UTF_8));

        byte[] result = service.downloadDocument("app-1", "doc-1");

        assertArrayEquals("pdf-bytes".getBytes(StandardCharsets.UTF_8), result);
        verify(auditLogService).logDocumentAction(eq("app-1"), eq("APPLICATION_DOCUMENT_DOWNLOADED"), eq("DOCUMENT"), anyString());
    }

    @Test
    @DisplayName("refuses a document that belongs to a different application")
    void refusesDocumentFromAnotherApplication() {
        Document document = document("doc-1", "app-OTHER", "cv.pdf", "cvs/app-OTHER/doc-1.pdf");
        when(documentRepository.findById("doc-1")).thenReturn(Optional.of(document));

        assertThrows(IllegalArgumentException.class, () -> service.downloadDocument("app-1", "doc-1"));
    }

    @Test
    @DisplayName("refuses a document id that does not exist")
    void refusesMissingDocument() {
        when(documentRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.downloadDocument("app-1", "ghost"));
    }

    @Test
    @DisplayName("bulk zip includes owned documents and skips missing or not-owned ones rather than failing")
    void bulkZipSkipsBadEntriesAndIncludesGoodOnes() throws IOException {
        Document owned = document("doc-1", "app-1", "cv.pdf", "cvs/app-1/doc-1.pdf");
        Document notOwned = document("doc-2", "app-OTHER", "other.pdf", "cvs/app-OTHER/doc-2.pdf");

        when(documentRepository.findById("doc-1")).thenReturn(Optional.of(owned));
        when(documentRepository.findById("doc-2")).thenReturn(Optional.of(notOwned));
        when(documentRepository.findById("doc-missing")).thenReturn(Optional.empty());
        when(storageService.download("cvs/app-1/doc-1.pdf")).thenReturn("cv-bytes".getBytes(StandardCharsets.UTF_8));

        byte[] zipBytes = service.bulkDownloadAsZip("app-1", List.of("doc-1", "doc-2", "doc-missing"));

        List<String> entryNames = new java.util.ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryNames.add(entry.getName());
            }
        }

        assertEquals(1, entryNames.size());
        assertEquals("cv.pdf", entryNames.get(0));
        verify(storageService, never()).download("cvs/app-OTHER/doc-2.pdf");
    }
}
