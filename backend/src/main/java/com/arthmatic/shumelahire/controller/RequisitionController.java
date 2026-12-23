package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.RequisitionRoutingResponse;
import com.arthmatic.shumelahire.dto.RequisitionSummaryResponse;
import com.arthmatic.shumelahire.dto.VerificationRequirementsRequest;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.RequisitionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import com.arthmatic.shumelahire.security.RequisitionAccess;

import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/requisitions")
public class RequisitionController {

    @Autowired
    private RequisitionService requisitionService;

    @Autowired
    private com.arthmatic.shumelahire.service.kpi.TimeToHireKpiService timeToHireKpiService;

    @Autowired
    private UserDataRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired
    private com.arthmatic.shumelahire.security.ActorResolver actorResolver;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Page<Requisition>> list(
            Authentication authentication,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean mine,
            @PageableDefault(size = 20, sort = "createdAt") Pageable pageable) {

        String ownerId = actorResolver.ownerFilter(mine, authentication);

        // An HR Administrator prepares postings from approved requisitions and sees no others.
        if (RequisitionAccess.seesOnlyApproved(authentication)) {
            if (status != null && !RequisitionStatus.APPROVED.name().equals(status)) {
                return ResponseEntity.ok(Page.empty(pageable));
            }
            return ResponseEntity.ok(requisitionService.search(RequisitionStatus.APPROVED, pageable, ownerId));
        }
        if (status != null) {
            try {
                RequisitionStatus rs = RequisitionStatus.valueOf(status);
                return ResponseEntity.ok(requisitionService.search(rs, pageable, ownerId));
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().build();
            }
        }
        return ResponseEntity.ok(requisitionService.search(null, pageable, ownerId));
    }

    /**
     * Every requisition the calling Hiring Manager is assigned to — additive alongside {@link #list},
     * which stays tenant-wide for every role exactly as today. The anchor for the dashboard's other
     * "mine" views (Job Postings, Applications, Interviews), which all join off these ids.
     */
    @GetMapping("/mine")
    @PreAuthorize("hasAnyRole('HIRING_MANAGER', 'ADMIN')")
    public ResponseEntity<List<Requisition>> mine(Authentication authentication) {
        String hiringManagerId = actorResolver.userId(authentication).orElse(null);
        if (hiringManagerId == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(requisitionService.findByHiringManagerId(hiringManagerId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Requisition> getById(Authentication authentication, @PathVariable String id) {
        return requisitionService.findById(id)
                .filter(requisition -> RequisitionAccess.mayRead(authentication, requisition))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Counts for the whole queue.
     * GET /api/requisitions/summary
     *
     * <p>Every figure here describes the entire set, which is the point: the list currently derives
     * its tab counts and most of its tiles from the twenty rows it happens to have loaded, so the
     * numbers change when you paginate.
     *
     * <p>Declared before {@code /{id}} so the literal path is not captured as an id. Spring resolves
     * the more specific pattern first regardless, but the ordering makes that obvious to a reader.
     */
    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE')")
    public ResponseEntity<RequisitionSummaryResponse> summary(
            @RequestParam(defaultValue = "false") boolean mine, Authentication authentication) {
        return ResponseEntity.ok(requisitionService.summary(actorResolver.ownerFilter(mine, authentication)));
    }

    /**
     * The four-bucket time-to-hire dashboard — register #40. Declared before {@code /{id}} for the
     * same reason {@code /summary} is: Spring resolves the literal path first regardless, but the
     * ordering makes that obvious to a reader.
     */
    @GetMapping("/kpi-summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE')")
    public ResponseEntity<com.arthmatic.shumelahire.dto.TimeToHireKpiSummaryResponse> kpiSummary(
            @RequestParam(defaultValue = "false") boolean mine, Authentication authentication) {
        return ResponseEntity.ok(timeToHireKpiService.summary(actorResolver.ownerFilter(mine, authentication)));
    }

    /**
     * Why this requisition needs the approvers it needs.
     * GET /api/requisitions/{id}/routing
     *
     * <p>Separate from the requisition itself because this controller returns the entity directly,
     * and widening that shape affects every caller. The routing is derived on each request rather
     * than stored, so it stays correct if the band or the configured threshold changes.
     */
    @GetMapping("/{id}/routing")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<RequisitionRoutingResponse> getRouting(Authentication authentication, @PathVariable String id) {
        return requisitionService.findById(id)
                .filter(requisition -> RequisitionAccess.mayRead(authentication, requisition))
                .map(requisition -> ResponseEntity.ok(RequisitionRoutingResponse.of(
                        requisition,
                        requisitionService.requiredChain(requisition),
                        requisitionService.routingRationale(requisition),
                        requisitionService.pendingStage(requisition))))
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Register #45 — behavioural competencies present on the linked job profile but missing from
     * this requisition. Empty when there is no linked profile, or nothing is missing. Warning-level
     * only — this never blocks anything, it only names a gap for staff to see.
     */
    @GetMapping("/{id}/competency-check")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<String>> competencyCheck(Authentication authentication, @PathVariable String id) {
        return requisitionService.findById(id)
                .filter(requisition -> RequisitionAccess.mayRead(authentication, requisition))
                .map(requisition -> ResponseEntity.ok(requisitionService.validateCompetencies(requisition)))
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<Requisition> create(Authentication authentication, @RequestBody Requisition requisition) {
        actorResolver.userId(authentication).ifPresent(requisition::setCreatedBy);
        return ResponseEntity.ok(requisitionService.create(requisition));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<Requisition> update(Authentication authentication, @PathVariable String id,
                                              @RequestBody Requisition requisition) {
        return ResponseEntity.ok(requisitionService.update(
                id, requisition, actorResolver.userId(authentication).orElse(null)));
    }

    /**
     * Set the verification a requisition requires before a candidate may progress past Background
     * Check, on any Job Posting subsequently raised from it.
     * PUT /api/requisitions/{id}/verification-requirements
     *
     * <p>Separate from the general update because that one is closed once a requisition leaves
     * DRAFT. ADMIN and HR_MANAGER may change it at any status. A RECRUITER raises the requisition and
     * sets its requirements while drafting it, but only while it is in DRAFT: after that this is the
     * control itself, not the requisition, and a recruiter who is blocked by it must not be able to
     * switch it off.</p>
     */
    @PutMapping("/{id}/verification-requirements")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> updateVerificationRequirements(Authentication authentication, @PathVariable String id,
            @RequestBody VerificationRequirementsRequest request, @RequestParam String updatedBy) {
        boolean draftOnly = authentication.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .noneMatch(a -> a.equals("ROLE_ADMIN") || a.equals("ROLE_HR_MANAGER"));
        try {
            return ResponseEntity.ok(requisitionService.updateVerificationRequirements(id, request, updatedBy, draftOnly));
        } catch (org.springframework.security.access.AccessDeniedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** Attach a job profile document to the requisition. One file per requisition. */
    @PostMapping("/{id}/job-profile")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> attachJobProfile(Authentication authentication, @PathVariable String id,
                                              @RequestParam("file") MultipartFile file) {
        try {
            Requisition requisition = requisitionService.attachJobProfile(
                    id, file, actorResolver.userId(authentication).orElse(null));
            return ResponseEntity.ok(requisition);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to store job profile document"));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private boolean isHiddenFrom(Authentication authentication, String id) {
        return RequisitionAccess.seesOnlyApproved(authentication)
                && requisitionService.findById(id)
                        .filter(requisition -> RequisitionAccess.mayRead(authentication, requisition))
                        .isEmpty();
    }

    /** A signed URL to download the attached job profile document. */
    @GetMapping("/{id}/job-profile")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getJobProfile(Authentication authentication, @PathVariable String id) {
        if (isHiddenFrom(authentication, id)) {
            return ResponseEntity.notFound().build();
        }
        try {
            String url = requisitionService.getJobProfileDownloadUrl(id);
            return ResponseEntity.ok(Map.of("url", url));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<Void> delete(Authentication authentication, @PathVariable String id) {
        requisitionService.delete(id, actorResolver.userId(authentication).orElse(null));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<Requisition> submit(Authentication authentication, @PathVariable String id) {
        return ResponseEntity.ok(requisitionService.submit(
                id, actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication)));
    }

    /**
     * Mark every position raised from this requisition as filled — register #40. Manual action
     * (Phase 1): there is no automatic derivation from job postings/accepted offers yet.
     */
    @PostMapping("/{id}/mark-filled")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> markFilled(Authentication authentication, @PathVariable String id) {
        try {
            return ResponseEntity.ok(requisitionService.markFilled(
                    id, actorResolver.userId(authentication).orElse(null)));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<Requisition> approve(Authentication authentication, @PathVariable String id,
                                               @RequestBody(required = false) ApprovalDecisionRequest body) {
        return ResponseEntity.ok(requisitionService.approve(
                id, actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication),
                body != null ? body.comment() : null));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<Requisition> reject(Authentication authentication, @PathVariable String id,
                                              @RequestBody(required = false) ApprovalDecisionRequest body) {
        return ResponseEntity.ok(requisitionService.reject(
                id, actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication),
                body != null ? body.comment() : null));
    }

    /**
     * Re-send the pending-approval notification without changing the requisition's status —
     * register item #41. POST /api/requisitions/{id}/resend
     */
    @PostMapping("/{id}/resend")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<Requisition> resend(Authentication authentication, @PathVariable String id) {
        return ResponseEntity.ok(requisitionService.resendApprovalNotification(
                id, actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication)));
    }

    /**
     * Users holding the role the requisition's current pending stage requires — the candidates a
     * forward may target. GET /api/requisitions/{id}/eligible-approvers
     */
    @GetMapping("/{id}/eligible-approvers")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE')")
    public ResponseEntity<List<EligibleApproverResponse>> eligibleApprovers(@PathVariable String id) {
        return ResponseEntity.ok(requisitionService.eligibleApprovers(id).stream()
                .map(EligibleApproverResponse::of)
                .toList());
    }

    /**
     * Named recruiters resolved to names, not just ids — register #48. GET
     * /api/requisitions/{id}/assigned-recruiters
     */
    @GetMapping("/{id}/assigned-recruiters")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<EligibleApproverResponse>> assignedRecruiters(Authentication authentication, @PathVariable String id) {
        if (isHiddenFrom(authentication, id)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(requisitionService.getAssignedRecruiters(id).stream()
                .map(EligibleApproverResponse::of)
                .toList());
    }

    /** Everyone who can be added to a requisition's team. GET /api/requisitions/team-candidates */
    @GetMapping("/team-candidates")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<List<TeamMemberResponse>> teamCandidates() {
        return ResponseEntity.ok(requisitionService.teamCandidates().stream().map(TeamMemberResponse::of).toList());
    }

    /** The people on this requisition's team. GET /api/requisitions/{id}/team */
    @GetMapping("/{id}/team")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<TeamMemberResponse>> team(Authentication authentication, @PathVariable String id) {
        if (isHiddenFrom(authentication, id)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(requisitionService.getTeam(id).stream().map(TeamMemberResponse::of).toList());
    }

    /** Replace the team, at any status. Answers with the saved team. PUT /api/requisitions/{id}/team */
    @PutMapping("/{id}/team")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<List<TeamMemberResponse>> updateTeam(Authentication authentication, @PathVariable String id,
                                                               @RequestBody TeamRequest body) {
        requisitionService.updateTeam(id, body.teamMemberIds(), actorResolver.userId(authentication).orElse(null));
        return ResponseEntity.ok(requisitionService.getTeam(id).stream().map(TeamMemberResponse::of).toList());
    }

    public record TeamRequest(List<String> teamMemberIds) {}

    /** {@code role} is the name shown to people, for example "HR Administrator". */
    public record TeamMemberResponse(String id, String name, String email, String role) {
        static TeamMemberResponse of(User user) {
            return new TeamMemberResponse(user.getId(), EligibleApproverResponse.of(user).name(),
                    user.getEmail(), user.getRole().getDisplayName());
        }
    }

    /**
     * Assign the requisition's current pending stage to a specific approver. POST
     * /api/requisitions/{id}/forward
     */
    @PostMapping("/{id}/forward")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> forward(Authentication authentication, @PathVariable String id,
                                      @RequestBody ForwardApprovalRequest body) {
        try {
            return ResponseEntity.ok(requisitionService.forwardApproval(
                    id, body.newApproverId(),
                    actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication),
                    body.comment()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** Optional body carrying an approver's comment. */
    public record ApprovalDecisionRequest(String comment) {}

    /** Body identifying who to forward the pending approval stage to. */
    public record ForwardApprovalRequest(String newApproverId, String comment) {}

    /** An approver eligible for the requisition's current pending stage. */
    public record EligibleApproverResponse(String id, String name, String role) {
        static EligibleApproverResponse of(User user) {
            return new EligibleApproverResponse(
                    user.getId(),
                    ((user.getFirstName() != null ? user.getFirstName() : "")
                            + " " + (user.getLastName() != null ? user.getLastName() : "")).trim(),
                    user.getRole().name());
        }
    }

    /**
     * Display name of the acting user, captured onto the approval record so the timeline shows a
     * person rather than an identifier.
     */

}
