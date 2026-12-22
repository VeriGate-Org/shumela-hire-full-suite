package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.DocumentLibraryCategory;
import com.arthmatic.shumelahire.entity.DocumentLibraryItem;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.DocumentLibraryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * A reusable, recruitment-scoped document library — register item #56. Read access matches
 * {@code InterviewController}'s own role set, since interview guides are the first consumer.
 * Write access (upload/new-version/deactivate) is narrower — whoever owns the content.
 */
@RestController
@RequestMapping("/api/document-library")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')")
public class DocumentLibraryController {

    private static final Logger logger = LoggerFactory.getLogger(DocumentLibraryController.class);

    @Autowired
    private DocumentLibraryService documentLibraryService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> upload(Authentication authentication,
                                     @RequestParam("file") MultipartFile file,
                                     @RequestParam String title,
                                     @RequestParam(required = false) String description,
                                     @RequestParam DocumentLibraryCategory category) {
        try {
            String actorId = actorResolver.userId(authentication).orElse(null);
            DocumentLibraryItem saved = documentLibraryService.upload(title, description, category, file, actorId);
            return ResponseEntity.status(HttpStatus.CREATED).body(saved);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            logger.error("Failed to upload document library item: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("error", "Failed to store file"));
        }
    }

    @GetMapping
    public ResponseEntity<List<DocumentLibraryItem>> list(@RequestParam DocumentLibraryCategory category) {
        return ResponseEntity.ok(documentLibraryService.listActive(category));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getById(@PathVariable String id) {
        try {
            return ResponseEntity.ok(documentLibraryService.getById(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<?> getDownloadUrl(@PathVariable String id) {
        try {
            return ResponseEntity.ok(Map.of("url", documentLibraryService.getDownloadUrl(id)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping(value = "/{id}/new-version", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> uploadNewVersion(Authentication authentication,
                                               @PathVariable String id,
                                               @RequestParam("file") MultipartFile file) {
        try {
            String actorId = actorResolver.userId(authentication).orElse(null);
            return ResponseEntity.ok(documentLibraryService.uploadNewVersion(id, file, actorId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            logger.error("Failed to upload new version for document library item {}: {}", id, e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("error", "Failed to store file"));
        }
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> deactivate(Authentication authentication, @PathVariable String id) {
        try {
            String actorId = actorResolver.userId(authentication).orElse(null);
            return ResponseEntity.ok(documentLibraryService.deactivate(id, actorId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
