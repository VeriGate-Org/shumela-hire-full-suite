package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.scoring.CandidateComparisonService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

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

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public CandidateComparisonResponse getComparison(@PathVariable String requisitionId) {
        return comparisonService.getComparison(requisitionId);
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
