package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.JobProfile;
import com.arthmatic.shumelahire.entity.JobProfileStatus;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.repository.JobProfileDataRepository;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * The HCBP-owned job-profile library: a versioned set of reusable role templates that can feed
 * new requisitions, distinct from {@code RequisitionService.attachJobProfile} (one ad-hoc file
 * attached to a single requisition, no versioning — that feature is untouched by this one).
 *
 * <p>Every edit appends a brand-new {@link JobProfileVersion} row rather than mutating an
 * existing one — the same pattern {@code EmployeeDocumentService.uploadDocument} already uses for
 * document versioning. That version history list is itself the audit trail IDC asked for; there
 * is no separate change-log structure here.
 */
@Service
@Transactional
public class JobProfileService {

    private static final Logger logger = LoggerFactory.getLogger(JobProfileService.class);

    private static final String ENTITY_TYPE = "JOB_PROFILE";

    @Autowired
    private JobProfileDataRepository jobProfileRepository;

    @Autowired
    private JobProfileVersionDataRepository jobProfileVersionRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private HtmlSanitizerService htmlSanitizerService;

    public JobProfile create(JobProfileVersion initialContent, String actorUserId, String actorName) {
        sanitizeContent(initialContent);

        JobProfile profile = new JobProfile();
        profile.setTitle(initialContent.getTitle());
        profile.setDepartment(initialContent.getDepartment());
        profile.setJobGrade(initialContent.getJobGrade());
        profile.setCurrentVersionNumber(1);
        profile.setStatus(JobProfileStatus.ACTIVE);
        profile.setOwnerUserId(actorUserId);
        profile.setCreatedBy(actorUserId);

        JobProfile savedProfile = jobProfileRepository.save(profile);

        initialContent.setJobProfileId(savedProfile.getId());
        initialContent.setVersionNumber(1);
        initialContent.setChangedByUserId(actorUserId);
        initialContent.setChangedByName(actorName);
        jobProfileVersionRepository.save(initialContent);

        audit(actorUserId, "JOB_PROFILE_CREATED", savedProfile.getId(),
                "Job profile created: " + savedProfile.getTitle());
        return savedProfile;
    }

    /**
     * Edit a job profile by appending a new content version. The old version is never mutated —
     * this is what makes the version list a trustworthy audit trail rather than a log that could
     * silently fall out of sync with the content it describes.
     */
    public JobProfile edit(String jobProfileId, JobProfileVersion newContent, String changeReason,
                            String actorUserId, String actorName) {
        sanitizeContent(newContent);

        JobProfile profile = jobProfileRepository.findById(jobProfileId)
                .orElseThrow(() -> new RuntimeException("Job profile not found: " + jobProfileId));

        List<JobProfileVersion> history = jobProfileVersionRepository.findVersionHistory(jobProfileId);
        int nextVersion = history.isEmpty() ? 1 : history.get(0).getVersionNumber() + 1;

        newContent.setJobProfileId(jobProfileId);
        newContent.setVersionNumber(nextVersion);
        newContent.setChangedByUserId(actorUserId);
        newContent.setChangedByName(actorName);
        newContent.setChangeReason(changeReason);
        jobProfileVersionRepository.save(newContent);

        profile.setTitle(newContent.getTitle());
        profile.setDepartment(newContent.getDepartment());
        profile.setJobGrade(newContent.getJobGrade());
        profile.setCurrentVersionNumber(nextVersion);
        profile.setUpdatedAt(java.time.LocalDateTime.now());
        JobProfile saved = jobProfileRepository.save(profile);

        audit(actorUserId, "JOB_PROFILE_VERSION_CREATED", jobProfileId,
                "New version " + nextVersion + " created"
                        + (changeReason != null && !changeReason.isBlank() ? "; reason: " + changeReason : ""));
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<JobProfile> findById(String jobProfileId) {
        return jobProfileRepository.findById(jobProfileId);
    }

    /**
     * The live content of a profile, resolved via {@code currentVersionNumber} rather than
     * simply the highest version number that exists — so a future rollback/archive feature can
     * change what "current" means without this resolution silently drifting.
     */
    @Transactional(readOnly = true)
    public Optional<JobProfileVersion> getCurrent(String jobProfileId) {
        return jobProfileRepository.findById(jobProfileId)
                .filter(p -> p.getCurrentVersionNumber() != null)
                .flatMap(p -> jobProfileVersionRepository.findByJobProfileIdAndVersionNumber(
                        jobProfileId, p.getCurrentVersionNumber()));
    }

    /** The library entries feeding the create-requisition picker. {@code status == null} -> ACTIVE only. */
    @Transactional(readOnly = true)
    public List<JobProfile> listLibrary(JobProfileStatus status) {
        return status == null ? jobProfileRepository.findAllActive() : jobProfileRepository.findAllByStatus(status);
    }

    /** The full version history for a profile — this list is the audit trail. */
    @Transactional(readOnly = true)
    public List<JobProfileVersion> getVersionHistory(String jobProfileId) {
        return jobProfileVersionRepository.findVersionHistory(jobProfileId);
    }

    @Transactional(readOnly = true)
    public Optional<JobProfileVersion> getVersion(String jobProfileId, Integer versionNumber) {
        return jobProfileVersionRepository.findByJobProfileIdAndVersionNumber(jobProfileId, versionNumber);
    }

    public JobProfile archive(String jobProfileId, String actorUserId) {
        JobProfile profile = jobProfileRepository.findById(jobProfileId)
                .orElseThrow(() -> new RuntimeException("Job profile not found: " + jobProfileId));
        profile.setStatus(JobProfileStatus.ARCHIVED);
        profile.setUpdatedAt(java.time.LocalDateTime.now());
        JobProfile saved = jobProfileRepository.save(profile);
        audit(actorUserId, "JOB_PROFILE_ARCHIVED", jobProfileId, "Job profile archived: " + saved.getTitle());
        return saved;
    }

    public JobProfile reactivate(String jobProfileId, String actorUserId) {
        JobProfile profile = jobProfileRepository.findById(jobProfileId)
                .orElseThrow(() -> new RuntimeException("Job profile not found: " + jobProfileId));
        profile.setStatus(JobProfileStatus.ACTIVE);
        profile.setUpdatedAt(java.time.LocalDateTime.now());
        JobProfile saved = jobProfileRepository.save(profile);
        audit(actorUserId, "JOB_PROFILE_REACTIVATED", jobProfileId, "Job profile reactivated: " + saved.getTitle());
        return saved;
    }

    /**
     * Sanitized once, at creation of a version, never on read — a version is never mutated after
     * it's saved (see the class javadoc), so there is no later point this needs to run again.
     */
    private void sanitizeContent(JobProfileVersion content) {
        content.setDescription(htmlSanitizerService.sanitize(content.getDescription()));
        content.setRequirements(htmlSanitizerService.sanitize(content.getRequirements()));
        content.setResponsibilities(htmlSanitizerService.sanitize(content.getResponsibilities()));
        content.setQualifications(htmlSanitizerService.sanitize(content.getQualifications()));
    }

    // -- Audit ----------------------------------------------------------------

    /**
     * Write an audit entry, and never let an audit failure undo the change that prompted it —
     * same policy as {@code RequisitionService.audit}.
     */
    private void audit(String actorUserId, String action, String jobProfileId, String details) {
        try {
            auditLogService.saveLog(
                    actorUserId != null ? actorUserId : "SYSTEM",
                    action,
                    ENTITY_TYPE,
                    jobProfileId,
                    details);
        } catch (Exception e) {
            logger.error("Audit entry {} for job profile {} was NOT written", action, jobProfileId, e);
        }
    }
}
