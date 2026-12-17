package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.DocumentLibraryCategory;
import com.arthmatic.shumelahire.entity.DocumentLibraryItem;
import com.arthmatic.shumelahire.repository.DocumentLibraryDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * A reusable, recruitment-scoped document library — register item #56. First consumer is
 * interview guides, but the service itself is category-generic.
 */
@Service
@Transactional
public class DocumentLibraryService {

    private static final Logger logger = LoggerFactory.getLogger(DocumentLibraryService.class);
    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024; // 10MB
    private static final String ENTITY_TYPE = "DOCUMENT_LIBRARY_ITEM";
    private static final String FOLDER = "document-library";

    @Autowired
    private DocumentLibraryDataRepository documentLibraryRepository;

    @Autowired
    private StorageService storageService;

    @Autowired
    private AuditLogService auditLogService;

    public DocumentLibraryItem upload(String title, String description, DocumentLibraryCategory category,
                                       MultipartFile file, String uploadedBy) throws IOException {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File size exceeds 10MB limit");
        }

        String storageKey = storageService.store(file, FOLDER);

        DocumentLibraryItem item = new DocumentLibraryItem();
        item.setTitle(title);
        item.setDescription(description);
        item.setCategory(category);
        item.setFilename(file.getOriginalFilename());
        item.setStorageKey(storageKey);
        item.setFileSize(file.getSize());
        item.setContentType(file.getContentType());
        item.setVersion(1);
        item.setIsActive(true);
        item.setUploadedBy(uploadedBy);

        DocumentLibraryItem saved = documentLibraryRepository.save(item);
        auditLogService.saveLog(uploadedBy, "DOCUMENT_LIBRARY_ITEM_UPLOADED", ENTITY_TYPE, saved.getId(),
                String.format("Uploaded %s: %s", category, file.getOriginalFilename()));
        logger.info("Document library item {} uploaded ({})", saved.getId(), category);
        return saved;
    }

    /** Replaces the file in place, bumping version — every Interview already pointing at this
     *  item's id picks up the new file on next view (always-latest, not pinned). */
    public DocumentLibraryItem uploadNewVersion(String id, MultipartFile file, String actorUserId) throws IOException {
        DocumentLibraryItem item = requireById(id);
        if (file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File size exceeds 10MB limit");
        }

        String oldKey = item.getStorageKey();
        String newKey = storageService.store(file, FOLDER);
        item.setStorageKey(newKey);
        item.setFilename(file.getOriginalFilename());
        item.setFileSize(file.getSize());
        item.setContentType(file.getContentType());
        item.setVersion((item.getVersion() == null ? 1 : item.getVersion()) + 1);
        item.setUpdatedAt(LocalDateTime.now());

        DocumentLibraryItem saved = documentLibraryRepository.save(item);
        try {
            storageService.delete(oldKey);
        } catch (IOException e) {
            logger.warn("Could not delete superseded document library file {}: {}", oldKey, e.getMessage());
        }

        auditLogService.saveLog(actorUserId, "DOCUMENT_LIBRARY_ITEM_VERSIONED", ENTITY_TYPE, saved.getId(),
                String.format("Uploaded version %d for %s", saved.getVersion(), saved.getTitle()));
        return saved;
    }

    public DocumentLibraryItem deactivate(String id, String actorUserId) {
        DocumentLibraryItem item = requireById(id);
        item.setIsActive(false);
        item.setUpdatedAt(LocalDateTime.now());
        DocumentLibraryItem saved = documentLibraryRepository.save(item);
        auditLogService.saveLog(actorUserId, "DOCUMENT_LIBRARY_ITEM_DEACTIVATED", ENTITY_TYPE, saved.getId(),
                "Deactivated " + saved.getTitle());
        return saved;
    }

    @Transactional(readOnly = true)
    public List<DocumentLibraryItem> listActive(DocumentLibraryCategory category) {
        return documentLibraryRepository.findActiveByCategory(category);
    }

    @Transactional(readOnly = true)
    public DocumentLibraryItem getById(String id) {
        return requireById(id);
    }

    public String getDownloadUrl(String id) {
        DocumentLibraryItem item = requireById(id);
        return storageService.generateSignedUrl(item.getStorageKey(), Duration.ofMinutes(15));
    }

    private DocumentLibraryItem requireById(String id) {
        return documentLibraryRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Document library item not found: " + id));
    }
}
