package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.SignOffStateResponse;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.SignOffAction;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.PreferredCandidateSignOffService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * The formal multi-party sign-off chain on a requisition's preferred candidate — register #122,
 * mirroring the real IDC appointment memo's RECOMMENDED BY / SUPPORTED BY / APPROVED BY block.
 * The role actually permitted to decide a given stage is narrower than this controller's
 * {@code @PreAuthorize} and is enforced inside {@link PreferredCandidateSignOffService}, the same
 * broad-controller/narrow-service split {@code RequisitionController}'s approve/reject already use.
 */
@RestController
@RequestMapping("/api/requisitions/{requisitionId}/sign-off")
public class PreferredCandidateSignOffController {

    @Autowired
    private PreferredCandidateSignOffService signOffService;

    @Autowired
    private ActorResolver actorResolver;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public SignOffStateResponse getSignOffState(@PathVariable String requisitionId) {
        return signOffService.getSignOffState(requisitionId);
    }

    @PostMapping("/start")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public Requisition startSignOff(Authentication authentication, @PathVariable String requisitionId) {
        String actorId = actorResolver.actingUserId(authentication);
        String actorName = actorResolver.userName(authentication);
        return signOffService.startSignOff(requisitionId, actorId, actorName);
    }

    @PostMapping("/decide")
    @PreAuthorize("hasAnyRole('ADMIN', 'HIRING_MANAGER', 'HR_MANAGER', 'EXECUTIVE')")
    public Requisition decide(Authentication authentication, @PathVariable String requisitionId,
                               @RequestBody Map<String, String> request) {
        String actorId = actorResolver.actingUserId(authentication);
        String actorName = actorResolver.userName(authentication);
        SignOffAction action = SignOffAction.valueOf(request.get("action"));
        return signOffService.decide(requisitionId, action, actorId, actorName, request.get("comment"));
    }

    /** Who the current stage's "Reassign" picker should offer — register #125. */
    @GetMapping("/eligible-approvers")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public List<EligibleApproverResponse> eligibleApprovers(@PathVariable String requisitionId) {
        return signOffService.eligibleApprovers(requisitionId).stream()
                .map(EligibleApproverResponse::of)
                .toList();
    }

    @PostMapping("/reassign")
    @PreAuthorize("hasAnyRole('ADMIN', 'HIRING_MANAGER', 'HR_MANAGER', 'EXECUTIVE')")
    public Requisition reassign(Authentication authentication, @PathVariable String requisitionId,
                                 @RequestBody Map<String, String> request) {
        String actorId = actorResolver.actingUserId(authentication);
        String actorName = actorResolver.userName(authentication);
        return signOffService.reassignStage(requisitionId, request.get("newAssigneeId"), actorId, actorName,
                request.get("comment"));
    }

    /** An approver eligible for the sign-off chain's current pending stage. */
    public record EligibleApproverResponse(String id, String name, String role) {
        static EligibleApproverResponse of(User user) {
            String name = ((user.getFirstName() != null ? user.getFirstName() : "")
                    + " " + (user.getLastName() != null ? user.getLastName() : "")).trim();
            return new EligibleApproverResponse(user.getId(), name.isBlank() ? user.getEmail() : name,
                    user.getRole().getDisplayName());
        }
    }
}
