package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Serves the actual bytes of a candidate's application documents (CVs and supporting files) —
 * the one thing {@code ApplicationController} never did. Before this, {@code GET
 * /applications/{id}/documents} returned only {@link com.arthmatic.shumelahire.dto.DocumentResponse}
 * metadata; there was no endpoint anywhere that handed back the file itself.
 *
 * <p>Raw bytes, not a signed URL — a CV is POPIA-sensitive personal data, and a signed URL is a
 * bearer token valid for its whole lifetime regardless of who holds it, bypassing whatever
 * {@code @PreAuthorize} check gated the request that minted it. Re-running the access check on
 * every fetch is the point, matching {@code ESignatureController.getSignedDocument}'s precedent
 * for comparably sensitive documents.
 *
 * <p>{@link #bulkDownloadAsZip} mirrors {@code EmployeeDocumentService.bulkDownloadAsZip}'s
 * structure exactly: skip and warn on a missing or not-owned document rather than failing the
 * whole batch for one bad id.
 */
@Service
public class ApplicationDocumentService {

    private static final Logger logger = LoggerFactory.getLogger(ApplicationDocumentService.class);

    @Autowired
    private DocumentDataRepository documentRepository;

    @Autowired
    private StorageService storageService;

    @Autowired
    private AuditLogService auditLogService;

    public byte[] downloadDocument(String applicationId, String documentId) throws IOException {
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found: " + documentId));

        if (!applicationId.equals(document.getApplicationId())) {
            throw new IllegalArgumentException("Document does not belong to application");
        }

        byte[] bytes = storageService.download(document.getUrl());

        auditLogService.logDocumentAction(applicationId, "APPLICATION_DOCUMENT_DOWNLOADED", "DOCUMENT",
                document.getType() + ": " + document.getFilename());

        return bytes;
    }

    public byte[] bulkDownloadAsZip(String applicationId, List<String> documentIds) throws IOException {
        logger.info("Bulk downloading {} documents for application: {}", documentIds.size(), applicationId);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (String documentId : documentIds) {
                Document document = documentRepository.findById(documentId).orElse(null);

                if (document == null || !applicationId.equals(document.getApplicationId())) {
                    logger.warn("Skipping document {} - not found or not owned by application {}",
                            documentId, applicationId);
                    continue;
                }

                try {
                    byte[] fileBytes = storageService.download(document.getUrl());
                    ZipEntry entry = new ZipEntry(document.getFilename() != null
                            ? document.getFilename() : documentId + ".dat");
                    zos.putNextEntry(entry);
                    zos.write(fileBytes);
                    zos.closeEntry();

                    auditLogService.logDocumentAction(applicationId, "APPLICATION_DOCUMENT_DOWNLOADED", "DOCUMENT",
                            document.getType() + ": " + document.getFilename());
                } catch (IOException e) {
                    logger.warn("Failed to add document {} to ZIP: {}", documentId, e.getMessage());
                }
            }
        }

        return baos.toByteArray();
    }
}
