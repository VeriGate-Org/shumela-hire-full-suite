package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.DocumentLibraryCategory;
import com.arthmatic.shumelahire.entity.DocumentLibraryItem;
import com.arthmatic.shumelahire.repository.DocumentLibraryDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Register #56 — a reusable, recruitment-scoped document library, first wired to interview
 * guides. These pin: upload creates version 1, a new version replaces the file in place (same
 * id, bumped version — always-latest, not pinned the way a Job Profile version is), and
 * deactivate soft-deletes rather than removing the record.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DocumentLibraryServiceTest {

    @Mock
    private DocumentLibraryDataRepository documentLibraryRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private AuditLogService auditLogService;

    private DocumentLibraryService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new DocumentLibraryService();
        ReflectionTestUtils.setField(service, "documentLibraryRepository", documentLibraryRepository);
        ReflectionTestUtils.setField(service, "storageService", storageService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);

        when(documentLibraryRepository.save(any(DocumentLibraryItem.class))).thenAnswer(inv -> {
            DocumentLibraryItem item = inv.getArgument(0);
            if (item.getId() == null) item.setId("doclib-1");
            return item;
        });
        when(storageService.store(any(), eq("document-library"))).thenReturn("document-library/abc123.pdf");
    }

    private static MockMultipartFile file(String filename) {
        return new MockMultipartFile("file", filename, "application/pdf", "content".getBytes());
    }

    @Test
    @DisplayName("uploading creates version 1, active, with the stored key and filename")
    void uploadCreatesVersionOne() throws Exception {
        DocumentLibraryItem saved = service.upload("Technical Interview Guide", "For engineering roles",
                DocumentLibraryCategory.INTERVIEW_GUIDE, file("guide.pdf"), "user-1");

        assertEquals(1, saved.getVersion());
        assertTrue(saved.getIsActive());
        assertEquals("document-library/abc123.pdf", saved.getStorageKey());
        assertEquals("guide.pdf", saved.getFilename());
        assertEquals(DocumentLibraryCategory.INTERVIEW_GUIDE, saved.getCategory());
        verify(auditLogService).saveLog(eq("user-1"), eq("DOCUMENT_LIBRARY_ITEM_UPLOADED"), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("uploading a new version replaces the file in place and bumps the version, same id")
    void uploadNewVersionReplacesFileInPlace() throws Exception {
        DocumentLibraryItem existing = new DocumentLibraryItem();
        existing.setId("doclib-1");
        existing.setVersion(1);
        existing.setStorageKey("document-library/old.pdf");
        when(documentLibraryRepository.findById("doclib-1")).thenReturn(Optional.of(existing));
        when(storageService.store(any(), eq("document-library"))).thenReturn("document-library/new.pdf");

        DocumentLibraryItem saved = service.uploadNewVersion("doclib-1", file("guide-v2.pdf"), "user-1");

        assertEquals("doclib-1", saved.getId());
        assertEquals(2, saved.getVersion());
        assertEquals("document-library/new.pdf", saved.getStorageKey());
        verify(storageService).delete("document-library/old.pdf");
        verify(auditLogService).saveLog(eq("user-1"), eq("DOCUMENT_LIBRARY_ITEM_VERSIONED"), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("deactivate sets isActive false rather than deleting the record")
    void deactivateSoftDeletes() {
        DocumentLibraryItem existing = new DocumentLibraryItem();
        existing.setId("doclib-1");
        existing.setIsActive(true);
        when(documentLibraryRepository.findById("doclib-1")).thenReturn(Optional.of(existing));

        DocumentLibraryItem saved = service.deactivate("doclib-1", "user-1");

        assertFalse(saved.getIsActive());
        verify(documentLibraryRepository).save(existing);
    }

    @Test
    @DisplayName("listActive delegates to the category-scoped repository query")
    void listActiveDelegatesToRepository() {
        DocumentLibraryItem item = new DocumentLibraryItem();
        item.setId("doclib-1");
        when(documentLibraryRepository.findActiveByCategory(DocumentLibraryCategory.INTERVIEW_GUIDE))
                .thenReturn(List.of(item));

        List<DocumentLibraryItem> result = service.listActive(DocumentLibraryCategory.INTERVIEW_GUIDE);

        assertEquals(1, result.size());
        assertEquals("doclib-1", result.get(0).getId());
    }

    @Test
    @DisplayName("uploading an empty file is refused before anything is stored")
    void uploadRefusesEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]);

        assertThrows(IllegalArgumentException.class,
                () -> service.upload("Title", null, DocumentLibraryCategory.INTERVIEW_GUIDE, empty, "user-1"));
        verifyNoInteractions(storageService);
    }
}
