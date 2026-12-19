package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.DelinquentRegisterCheckResult;
import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.DelinquentRegisterService;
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
 * Register #17 — IDC's internal fraud/non-delivery (delinquent) register, checked by ID number.
 * Upload is narrower than the check-read role set, since this is a compliance dataset: only
 * {@code ADMIN}/{@code HR_MANAGER} may replace it, matching {@code DocumentLibraryController}'s
 * (#56) own write/read split.
 */
@RestController
@RequestMapping("/api/delinquent-register")
public class DelinquentRegisterController {

    private static final Logger logger = LoggerFactory.getLogger(DelinquentRegisterController.class);

    @Autowired
    private DelinquentRegisterService delinquentRegisterService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> upload(Authentication authentication, @RequestParam("file") MultipartFile file) {
        try {
            String actorId = actorResolver.actingUserId(authentication);
            List<DelinquentRegisterEntry> saved = delinquentRegisterService.replaceRegister(file, actorId);
            return ResponseEntity.ok(Map.of("entryCount", saved.size()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            logger.error("Failed to parse delinquent register upload", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Could not read the uploaded file"));
        }
    }

    /**
     * The candidate's own ID number already on file, for the check form to pre-fill — register
     * #17's own "we already have this, don't make the reviewer retype it" follow-up.
     */
    @GetMapping("/applications/{applicationId}/id-number")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> applicantIdNumber(@PathVariable String applicationId) {
        try {
            String idNumber = delinquentRegisterService.getApplicantIdNumber(applicationId);
            return ResponseEntity.ok(Map.of("idNumber", idNumber == null ? "" : idNumber));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/check")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> check(Authentication authentication, @RequestBody Map<String, String> request) {
        String idNumber = request.get("idNumber");
        String applicationId = request.get("applicationId");
        if (idNumber == null || idNumber.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "idNumber is required"));
        }

        String actorId = actorResolver.actingUserId(authentication);
        DelinquentRegisterCheckResult result = delinquentRegisterService.check(idNumber, applicationId, actorId);
        return ResponseEntity.ok(result);
    }
}
