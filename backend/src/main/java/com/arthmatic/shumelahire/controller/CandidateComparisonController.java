package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.ReportingService;
import com.arthmatic.shumelahire.service.scoring.CandidateComparisonService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

/**
 * Candidate comparison and the preferred-candidate decision for a requisition — the real IDC
 * "TA Integrated Matrix" template's "Totals" sheet, built against ShumelaHire's own data. Mirrors
 * the same role split {@code RequisitionController}'s mutation endpoints already use.
 */
@RestController
@RequestMapping("/api/requisitions/{requisitionId}/candidate-comparison")
public class CandidateComparisonController {

    @Autowired
    private CandidateComparisonService comparisonService;

    @Autowired
    private ActorResolver actorResolver;

    @Autowired
    private ReportingService reportingService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public CandidateComparisonResponse getComparison(@PathVariable String requisitionId) {
        return comparisonService.getComparison(requisitionId);
    }

    /** Register #124 (planned): a branded PDF download of this exact comparison — same read-role
     *  set as {@link #getComparison}, since this is just another way of viewing the same data. */
    @GetMapping("/report/pdf")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<byte[]> downloadComparisonPdf(@PathVariable String requisitionId) {
        try {
            byte[] pdf = reportingService.generateCandidateComparisonPdf(requisitionId);
            HttpHeaders headers = new HttpHeaders();
            headers.add("Content-Disposition", "attachment; filename=candidate-comparison-" + requisitionId + ".pdf");
            headers.add("Content-Type", "application/pdf");
            return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping("/preferred-candidate")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public Requisition markPreferred(Authentication authentication, @PathVariable String requisitionId,
                                      @RequestBody Map<String, String> request) {
        String actorId = actorResolver.actingUserId(authentication);
        String actorName = actorResolver.userName(authentication);
        return comparisonService.markPreferred(requisitionId, request.get("applicationId"),
                request.get("justification"), actorId, actorName);
    }

    @DeleteMapping("/preferred-candidate")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public Requisition clearPreferred(Authentication authentication, @PathVariable String requisitionId) {
        String actorId = actorResolver.actingUserId(authentication);
        return comparisonService.clearPreferred(requisitionId, actorId);
    }
}
