package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.JobProfile;
import com.arthmatic.shumelahire.entity.JobProfileStatus;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.JobProfileService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * The HCBP-owned job-profile library — distinct from
 * {@code RequisitionController}'s {@code /{id}/job-profile} endpoints, which attach a single
 * ad-hoc file to one requisition and are untouched by this controller.
 */
@RestController
@RequestMapping("/api/job-profiles")
public class JobProfileController {

    @Autowired
    private JobProfileService jobProfileService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'LINE_MANAGER')")
    public ResponseEntity<JobProfile> create(Authentication authentication, @RequestBody JobProfileVersion content) {
        JobProfile saved = jobProfileService.create(
                content, actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication));
        return ResponseEntity.ok(saved);
    }

    /** Library picker feeding new requisitions. Defaults to ACTIVE entries only. */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'HIRING_MANAGER', 'RECRUITER', 'EXECUTIVE')")
    public ResponseEntity<List<JobProfile>> list(@RequestParam(required = false) String status) {
        JobProfileStatus parsed = status != null ? JobProfileStatus.valueOf(status) : null;
        return ResponseEntity.ok(jobProfileService.listLibrary(parsed));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'HIRING_MANAGER', 'RECRUITER', 'EXECUTIVE')")
    public ResponseEntity<?> getById(@PathVariable String id) {
        return jobProfileService.findById(id)
                .map(profile -> {
                    JobProfileVersion current = jobProfileService.getCurrent(id).orElse(null);
                    return ResponseEntity.ok(Map.of("profile", profile, "currentVersion",
                            current != null ? current : Map.of()));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** Edit = create a new version. The previous version is never mutated. */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'LINE_MANAGER')")
    public ResponseEntity<?> edit(Authentication authentication, @PathVariable String id,
                                   @RequestBody EditRequest body) {
        try {
            JobProfile saved = jobProfileService.edit(id, body.content(), body.changeReason(),
                    actorResolver.userId(authentication).orElse(null), actorResolver.userName(authentication));
            return ResponseEntity.ok(saved);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** Version history — this is the audit trail. */
    @GetMapping("/{id}/versions")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'HIRING_MANAGER', 'RECRUITER', 'EXECUTIVE')")
    public ResponseEntity<List<JobProfileVersion>> versionHistory(@PathVariable String id) {
        return ResponseEntity.ok(jobProfileService.getVersionHistory(id));
    }

    @GetMapping("/{id}/versions/{versionNumber}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'HIRING_MANAGER', 'RECRUITER', 'EXECUTIVE')")
    public ResponseEntity<JobProfileVersion> getVersion(@PathVariable String id, @PathVariable Integer versionNumber) {
        return jobProfileService.getVersion(id, versionNumber)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /** Lifecycle/ownership decision, not a content edit — ADMIN/HR_MANAGER only. */
    @PostMapping("/{id}/archive")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<JobProfile> archive(Authentication authentication, @PathVariable String id) {
        return ResponseEntity.ok(jobProfileService.archive(id, actorResolver.userId(authentication).orElse(null)));
    }

    @PostMapping("/{id}/reactivate")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<JobProfile> reactivate(Authentication authentication, @PathVariable String id) {
        return ResponseEntity.ok(jobProfileService.reactivate(id, actorResolver.userId(authentication).orElse(null)));
    }

    /** Body for an edit: the new content plus why it changed. */
    public record EditRequest(JobProfileVersion content, String changeReason) {}
}
