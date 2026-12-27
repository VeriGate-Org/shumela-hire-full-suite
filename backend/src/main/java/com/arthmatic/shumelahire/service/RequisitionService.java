package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.dto.RequisitionSummaryResponse;
import com.arthmatic.shumelahire.dto.VerificationRequirementsRequest;
import java.util.EnumMap;
import java.util.Map;
import java.time.LocalDateTime;
import com.arthmatic.shumelahire.entity.CompetencyCategory;
import com.arthmatic.shumelahire.entity.JobProfileCompetencyRating;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
import com.arthmatic.shumelahire.entity.RequisitionCompetency;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.DelegationMatrixService.ApprovalStage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional
public class RequisitionService {

    private static final Logger logger = LoggerFactory.getLogger(RequisitionService.class);

    /**
     * Entity type recorded on every requisition audit entry.
     *
     * <p>Must match the value the audit trail is queried by — the UI reads
     * {@code GET /api/audit/entity/REQUISITION/{id}}. Nothing in this codebase wrote audit entries
     * for requisitions before this constant existed, so every requisition audit tab was empty by
     * construction: the requests were well-formed and the answer was genuinely nothing.</p>
     */
    private static final String ENTITY_TYPE = "REQUISITION";

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private StorageService storageService;

    @Autowired
    private DelegationMatrixService delegationMatrixService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private HtmlSanitizerService htmlSanitizerService;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private RequisitionTeamNotifier teamNotifier;

    @Autowired
    private com.arthmatic.shumelahire.repository.DepartmentDataRepository departmentRepository;

    /** Optional: the verification provider is feature-flagged, so the bean may be absent. */
    @Autowired
    private ObjectProvider<BackgroundCheckService> backgroundCheckService;

    @Autowired
    private com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository jobProfileVersionRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public Page<Requisition> findAll(Pageable pageable) {
        return requisitionRepository.findAll(pageable);
    }

    public Page<Requisition> findByStatus(RequisitionStatus status, Pageable pageable) {
        return requisitionRepository.findByStatus(status, pageable);
    }

    /**
     * The queue, in one status or all of them when {@code status} is null. When {@code ownerId} is
     * given, only that person's own (see {@link OwnWork}), chosen before the page is cut.
     */
    public Page<Requisition> search(RequisitionStatus status, Pageable pageable, String ownerId) {
        Pageable read = ownerId == null ? pageable
                : PageRequest.of(0, Integer.MAX_VALUE, pageable.getSort());
        Page<Requisition> found = status == null ? findAll(read) : findByStatus(status, read);
        return ownerId == null ? found
                : OwnWork.page(found.getContent(), OwnWork.requisitionsOf(ownerId), pageable);
    }

    /** Every requisition this Hiring Manager is assigned to — the anchor for the "mine" views
     *  across Job Postings, Applications and Interviews, which all join off these ids. */
    public List<Requisition> findByHiringManagerId(String hiringManagerId) {
        return requisitionRepository.findByHiringManagerId(hiringManagerId);
    }

    /**
     * Counts for the whole queue, so the list's tabs and tiles stop describing the loaded page.
     *
     * <p>Reads each status once and derives both its count and the oldest wait from the same
     * result. On the DynamoDB backend {@code countByStatus} runs the same GSI query as fetching and
     * calls {@code size()} on it, so counting separately would double the reads for no benefit.
     *
     * <p>One index read per status — seven on the current enum. That is the honest cost of a figure
     * that is true, against a figure computed from twenty rows that is not.
     */
    public RequisitionSummaryResponse summary() {
        return summary(null);
    }

    /** As above, and when {@code ownerId} is given, counting only that person's own. */
    public RequisitionSummaryResponse summary(String ownerId) {
        Map<RequisitionStatus, List<Requisition>> byStatus = new EnumMap<>(RequisitionStatus.class);
        for (RequisitionStatus status : RequisitionStatus.values()) {
            List<Requisition> found = requisitionRepository.findByStatusOrderByCreatedAtDesc(status);
            byStatus.put(status, ownerId == null ? found
                    : found.stream().filter(OwnWork.requisitionsOf(ownerId)).toList());
        }
        return RequisitionSummaryResponse.from(byStatus, LocalDateTime.now());
    }

    public Optional<Requisition> findById(String id) {
        return requisitionRepository.findById(id);
    }

    public Requisition create(Requisition requisition) {
        requisition.setStatus(RequisitionStatus.DRAFT);
        requisition.setDescription(htmlSanitizerService.sanitize(requisition.getDescription()));
        requisition.setJustification(htmlSanitizerService.sanitize(requisition.getJustification()));
        requisition.setAssignedRecruiterIds(validateAndNormaliseRecruiterIds(requisition.getAssignedRecruiterIds()));
        requisition.setTeamMemberIds(validateTeam(null, requisition.getTeamMemberIds()));
        validateVerificationRequirementsOnCreate(requisition);
        requisition.setHrApproverId(resolveHrApprover(requisition.getHrApproverId(), requisition.getDepartment()));
        Requisition saved = requisitionRepository.save(requisition);

        audit(saved.getCreatedBy(), "REQUISITION_CREATED", saved.getId(),
                String.format("Requisition raised: %s (%s), band %s",
                        saved.getJobTitle(), saved.getDepartment(), band(saved)));
        return saved;
    }

    public Requisition update(String id, Requisition updated) {
        return update(id, updated, null);
    }

    /**
     * Amend a requisition, recording what actually changed.
     *
     * <p>The audit entry carries a before-and-after for each amended field rather than the bare fact
     * that an amendment occurred. On a requisition the material change is usually the salary band,
     * and a band edited upward after approval — or ahead of routing, to stay under a delegation
     * threshold — is precisely the event an auditor is looking for.</p>
     */
    public Requisition update(String id, Requisition updated, String actorUserId) {
        Requisition existing = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        if (existing.getStatus() != RequisitionStatus.DRAFT) {
            throw new IllegalStateException(
                    "Requisition can only be edited while in DRAFT status (current: " + existing.getStatus() + ")");
        }

        String sanitizedDescription = htmlSanitizerService.sanitize(updated.getDescription());
        String sanitizedJustification = htmlSanitizerService.sanitize(updated.getJustification());

        List<String> changes = new ArrayList<>();
        addChange(changes, "job title", existing.getJobTitle(), updated.getJobTitle());
        addChange(changes, "department", existing.getDepartment(), updated.getDepartment());
        addChange(changes, "location", existing.getLocation(), updated.getLocation());
        addChange(changes, "employment type", existing.getEmploymentType(), updated.getEmploymentType());
        addAmountChange(changes, "salary floor", existing.getSalaryMin(), updated.getSalaryMin());
        addAmountChange(changes, "salary ceiling", existing.getSalaryMax(), updated.getSalaryMax());
        addChange(changes, "description", existing.getDescription(), sanitizedDescription);
        addChange(changes, "justification", existing.getJustification(), sanitizedJustification);
        addChange(changes, "hiring manager", existing.getHiringManagerId(), updated.getHiringManagerId());
        addChange(changes, "executive approver", existing.getExecutiveApproverId(), updated.getExecutiveApproverId());
        List<String> normalisedRecruiterIds = validateAndNormaliseRecruiterIds(updated.getAssignedRecruiterIds());
        addChange(changes, "assigned recruiters", existing.getAssignedRecruiterIds(), normalisedRecruiterIds);
        List<String> team = validateTeam(existing.getTeamMemberIds(), updated.getTeamMemberIds());
        addChange(changes, "team", existing.getTeamMemberIds(), team);
        addChange(changes, "job profile", existing.getJobProfileId(), updated.getJobProfileId());
        addChange(changes, "job grade", existing.getJobGrade(), updated.getJobGrade());
        addChange(changes, "occupational level", existing.getOccupationalLevel(), updated.getOccupationalLevel());
        addChange(changes, "contract duration", existing.getContractDuration(), updated.getContractDuration());
        addChange(changes, "competencies", existing.getCompetencies(), updated.getCompetencies());
        addChange(changes, "time-to-hire target (working days)",
                existing.getTimeToHireTargetWorkingDays(), updated.getTimeToHireTargetWorkingDays());
        // The form's Verification step used to be dropped here: only create() stored it, so a draft
        // edited through the form silently kept its old requirements. Validated before any field is
        // written, so a bad code refuses the whole edit.
        changes.addAll(applyDraftVerificationRequirements(existing, updated));
        String hrApprover = resolveHrApprover(updated.getHrApproverId(), updated.getDepartment());
        addChange(changes, "HR approver", existing.getHrApproverId(), hrApprover);
        existing.setHrApproverId(hrApprover);

        existing.setJobTitle(updated.getJobTitle());
        existing.setDepartment(updated.getDepartment());
        existing.setLocation(updated.getLocation());
        existing.setEmploymentType(updated.getEmploymentType());
        existing.setSalaryMin(updated.getSalaryMin());
        existing.setSalaryMax(updated.getSalaryMax());
        existing.setDescription(sanitizedDescription);
        existing.setJustification(sanitizedJustification);
        existing.setHiringManagerId(updated.getHiringManagerId());
        existing.setExecutiveApproverId(updated.getExecutiveApproverId());
        existing.setAssignedRecruiterIds(normalisedRecruiterIds);
        existing.setTeamMemberIds(team);
        // #46: picking a job profile in edit mode previously had no effect past DRAFT — the
        // requisition's own save path never carried these across, only create() did.
        existing.setJobProfileId(updated.getJobProfileId());
        existing.setJobProfileVersionNumber(updated.getJobProfileVersionNumber());
        existing.setJobGrade(updated.getJobGrade());
        existing.setOccupationalLevel(updated.getOccupationalLevel());
        existing.setContractDuration(updated.getContractDuration());
        existing.setCompetencies(updated.getCompetencies());
        existing.setTimeToHireTargetWorkingDays(updated.getTimeToHireTargetWorkingDays());

        Requisition saved = requisitionRepository.save(existing);

        audit(actorUserId, "REQUISITION_UPDATED", id,
                changes.isEmpty()
                        ? "Requisition amended: no field values changed"
                        : "Requisition amended: " + String.join("; ", changes));
        return saved;
    }

    /**
     * Attach a job profile document to a requisition. One file per requisition, no version
     * history — the two fields it writes are the honest minimal shape for that, rather than a new
     * document-attachment subsystem.
     *
     * <p>Attached at the requisition rather than the job posting: a requisition exists first in
     * the flow, and {@code JobPosting.getRequisitionId()} already links back to it, so attaching
     * here avoids duplicating storage for the same document.
     */
    public Requisition attachJobProfile(String id, MultipartFile file, String actorUserId) throws IOException {
        Requisition requisition = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        String key = storageService.store(file, "job-profiles");
        requisition.setJobProfileDocumentKey(key);
        requisition.setJobProfileDocumentFilename(file.getOriginalFilename());

        Requisition saved = requisitionRepository.save(requisition);

        audit(actorUserId, "REQUISITION_JOB_PROFILE_ATTACHED", id,
                "Job profile attached: " + file.getOriginalFilename());
        return saved;
    }

    /**
     * A signed URL to the attached job profile document. Unlike a CV, this is a low-sensitivity
     * internal template document rather than personal data, so the signed-URL convenience
     * convention ({@code EmployeeController}'s precedent) fits here where it would not for a CV.
     */
    public String getJobProfileDownloadUrl(String id) {
        Requisition requisition = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        if (requisition.getJobProfileDocumentKey() == null) {
            throw new IllegalArgumentException("Requisition " + id + " has no job profile document attached");
        }

        return storageService.generateSignedUrl(requisition.getJobProfileDocumentKey(), Duration.ofMinutes(15));
    }

    /**
     * Sets the verification a requisition demands before a candidate may progress past Background
     * Check, for every Job Posting subsequently raised from it.
     *
     * <p>Separate from {@link #update(String, Requisition, String)} on purpose. That path refuses
     * anything past DRAFT, which is correct for the fields that describe the advertised role — but
     * the reason to add a verification requirement usually appears after the requisition has already
     * moved into approval, and a requisition does not reopen to DRAFT to accommodate it. Left to the
     * general edit path, there would be no way to require a criminal check once routing has started.</p>
     *
     * <p>Unknown check codes are refused rather than stored. A typo would otherwise be silently
     * unsatisfiable — no check of that type can ever complete, so every candidate on every posting
     * raised from this requisition would be blocked at Background Check for ever, with no clue why.</p>
     */
    public Requisition updateVerificationRequirements(String id, VerificationRequirementsRequest request,
                                                       String updatedBy) {
        return updateVerificationRequirements(id, request, updatedBy, false);
    }

    /**
     * As {@link #updateVerificationRequirements(String, VerificationRequirementsRequest, String)},
     * optionally confined to a requisition that is still in DRAFT.
     *
     * <p>A recruiter raises the requisition and so sets its verification requirements while drafting
     * it. Once it is submitted the requirement is a control on the recruiter's own pipeline, and
     * only ADMIN/HR_MANAGER may change it: a recruiter held up by a check must not be able to
     * switch it off. The controller passes {@code draftOnly} for every caller outside those roles.</p>
     */
    public Requisition updateVerificationRequirements(String id, VerificationRequirementsRequest request,
                                                       String updatedBy, boolean draftOnly) {
        Requisition requisition = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        if (draftOnly && requisition.getStatus() != RequisitionStatus.DRAFT) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Verification requirements can only be changed by HR once a requisition has been submitted "
                            + "(current status: " + requisition.getStatus() + ")");
        }

        List<String> requested = request.getRequiredCheckTypes() == null
                ? List.of()
                : new ArrayList<>(new LinkedHashSet<>(request.getRequiredCheckTypes()));

        List<String> unknown = rejectUnknownCheckTypes(requested);
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unknown verification check type(s): " + String.join(", ", unknown));
        }

        boolean enforce = Boolean.TRUE.equals(request.getEnforceCheckCompletion());
        if (enforce && requested.isEmpty()) {
            throw new IllegalArgumentException(
                    "Select at least one check to require before enforcing completion, "
                    + "otherwise the rule would block nobody and imply a control that is not there.");
        }

        Integer requiredReferenceCheckCount = request.getRequiredReferenceCheckCount();
        validateRequiredReferenceCheckCount(requiredReferenceCheckCount);

        boolean enforcePsychometric = Boolean.TRUE.equals(request.getEnforcePsychometricCompletion());
        boolean enforceDelinquent = Boolean.TRUE.equals(request.getEnforceDelinquentCheckCompletion());

        String previousTypes = requisition.getRequiredCheckTypes();
        boolean previousEnforce = Boolean.TRUE.equals(requisition.getEnforceCheckCompletion());
        Integer previousReferenceCheckCount = requisition.getRequiredReferenceCheckCount();
        boolean previousEnforcePsychometric = Boolean.TRUE.equals(requisition.getEnforcePsychometricCompletion());
        boolean previousEnforceDelinquent = Boolean.TRUE.equals(requisition.getEnforceDelinquentCheckCompletion());

        try {
            requisition.setRequiredCheckTypes(objectMapper.writeValueAsString(requested));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store the verification requirements", e);
        }
        requisition.setEnforceCheckCompletion(enforce);
        requisition.setRequiredReferenceCheckCount(requiredReferenceCheckCount);
        requisition.setEnforcePsychometricCompletion(enforcePsychometric);
        requisition.setEnforceDelinquentCheckCompletion(enforceDelinquent);
        requisition.onUpdate();

        Requisition saved = requisitionRepository.save(requisition);

        // Who tightened or relaxed a hiring control, and when, is exactly the question an auditor
        // asks. Record the before and after, not just that something changed.
        audit(updatedBy, "REQUISITION_VERIFICATION_REQUIREMENTS_UPDATED", saved.getId(),
                String.format("%s (ID: %s): enforcement %s -> %s, required checks %s -> %s, "
                                + "required reference checks %s -> %s, psychometric enforcement %s -> %s, "
                                + "delinquent-check enforcement %s -> %s",
                        saved.getJobTitle(), saved.getId(),
                        previousEnforce ? "on" : "off", enforce ? "on" : "off",
                        previousTypes == null || previousTypes.isBlank() ? "[]" : previousTypes,
                        requested,
                        previousReferenceCheckCount == null ? "default(2)" : previousReferenceCheckCount,
                        requiredReferenceCheckCount == null ? "default(2)" : requiredReferenceCheckCount,
                        previousEnforcePsychometric ? "on" : "off", enforcePsychometric ? "on" : "off",
                        previousEnforceDelinquent ? "on" : "off", enforceDelinquent ? "on" : "off"));

        logger.info("Verification requirements updated on requisition {} by {}: enforce={}, types={}",
                id, updatedBy, enforce, requested);

        return saved;
    }

    /**
     * Returns the requested codes that the provider catalogue does not recognise.
     *
     * <p>When the verification provider is not wired in there is no catalogue to check against, so
     * nothing is refused — an absent provider must not stop a requisition being configured for the
     * day it is present.</p>
     */
    /**
     * The create form carries a Verification step, so a requisition can arrive with its requirements
     * already set. Hold them to the same rules as
     * {@link #updateVerificationRequirements(String, VerificationRequirementsRequest, String)}.
     */
    private void validateVerificationRequirementsOnCreate(Requisition requisition) {
        List<String> requested = parseCheckTypes(requisition.getRequiredCheckTypes());
        validateCheckTypes(requested, Boolean.TRUE.equals(requisition.getEnforceCheckCompletion()));
        if (!requested.isEmpty()) {
            requisition.setRequiredCheckTypes(writeCheckTypes(requested));
        }
        validateRequiredReferenceCheckCount(requisition.getRequiredReferenceCheckCount());
    }

    /** Shared with {@link #updateVerificationRequirements}'s own inline check — kept as one place
     *  so the two paths can never silently drift on what "valid" means. */
    private void validateRequiredReferenceCheckCount(Integer count) {
        if (count != null && (count < 1 || count > 10)) {
            throw new IllegalArgumentException(
                    "Required reference check count must be between 1 and 10 (got " + count + ")");
        }
    }

    /**
     * The form's Verification step on a DRAFT edit. Applied only when the request carries the
     * fields, so a caller that does not send them leaves the stored requirements alone. Returns the
     * audit lines for what changed.
     */
    private List<String> applyDraftVerificationRequirements(Requisition existing, Requisition updated) {
        List<String> changes = new ArrayList<>();

        if (updated.getRequiredCheckTypes() != null || updated.getEnforceCheckCompletion() != null) {
            List<String> before = parseCheckTypes(existing.getRequiredCheckTypes());
            boolean enforceBefore = Boolean.TRUE.equals(existing.getEnforceCheckCompletion());

            List<String> after = updated.getRequiredCheckTypes() != null
                    ? parseCheckTypes(updated.getRequiredCheckTypes()) : before;
            boolean enforceAfter = updated.getEnforceCheckCompletion() != null
                    ? updated.getEnforceCheckCompletion() : enforceBefore;
            validateCheckTypes(after, enforceAfter);

            if (!before.equals(after)) {
                changes.add("required checks: " + before + " -> " + after);
                existing.setRequiredCheckTypes(writeCheckTypes(after));
            }
            if (enforceBefore != enforceAfter) {
                changes.add("check enforcement: " + (enforceBefore ? "on" : "off") + " -> " + (enforceAfter ? "on" : "off"));
                existing.setEnforceCheckCompletion(enforceAfter);
            }
        }

        // Independent field, independent "absent means leave alone" check — not folded into the
        // guard above, since a caller setting only this field (and neither DOTS field) must not
        // be treated as sending nothing.
        if (updated.getRequiredReferenceCheckCount() != null) {
            validateRequiredReferenceCheckCount(updated.getRequiredReferenceCheckCount());
            Integer before = existing.getRequiredReferenceCheckCount();
            if (!updated.getRequiredReferenceCheckCount().equals(before)) {
                changes.add("required reference checks: "
                        + (before == null ? "default(2)" : before) + " -> " + updated.getRequiredReferenceCheckCount());
                existing.setRequiredReferenceCheckCount(updated.getRequiredReferenceCheckCount());
            }
        }

        // Register #84 — same "absent means leave alone" treatment as the reference-check count
        // above, not the DOTS pair's "every call sets it" treatment, since this is the general
        // DRAFT edit path rather than the dedicated verification-requirements endpoint.
        if (updated.getEnforcePsychometricCompletion() != null) {
            boolean before = Boolean.TRUE.equals(existing.getEnforcePsychometricCompletion());
            boolean after = updated.getEnforcePsychometricCompletion();
            if (before != after) {
                changes.add("psychometric enforcement: " + (before ? "on" : "off") + " -> " + (after ? "on" : "off"));
                existing.setEnforcePsychometricCompletion(after);
            }
        }
        if (updated.getEnforceDelinquentCheckCompletion() != null) {
            boolean before = Boolean.TRUE.equals(existing.getEnforceDelinquentCheckCompletion());
            boolean after = updated.getEnforceDelinquentCheckCompletion();
            if (before != after) {
                changes.add("delinquent-check enforcement: " + (before ? "on" : "off") + " -> " + (after ? "on" : "off"));
                existing.setEnforceDelinquentCheckCompletion(after);
            }
        }

        return changes;
    }

    /** The stored JSON list of check codes, de-duplicated in order; empty when unset. */
    private List<String> parseCheckTypes(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            return new ArrayList<>(new LinkedHashSet<>(List.of(objectMapper.readValue(raw, String[].class))));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Required check types must be a JSON list of check codes");
        }
    }

    private String writeCheckTypes(List<String> codes) {
        try {
            return objectMapper.writeValueAsString(codes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store the verification requirements", e);
        }
    }

    /**
     * An unknown code would block every candidate for ever, and enforcement with nothing to check
     * implies a control that is not there.
     */
    private void validateCheckTypes(List<String> requested, boolean enforce) {
        List<String> unknown = rejectUnknownCheckTypes(requested);
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unknown verification check type(s): " + String.join(", ", unknown));
        }
        if (enforce && requested.isEmpty()) {
            throw new IllegalArgumentException(
                    "Select at least one check to require before enforcing completion, "
                    + "otherwise the rule would block nobody and imply a control that is not there.");
        }
    }

    private List<String> rejectUnknownCheckTypes(List<String> requested) {
        if (requested.isEmpty()) {
            return List.of();
        }
        BackgroundCheckService provider = backgroundCheckService.getIfAvailable();
        if (provider == null) {
            return List.of();
        }
        Set<String> known = provider.getAvailableCheckTypes().stream()
                .map(ct -> String.valueOf(((Map<?, ?>) ct).get("code")))
                .collect(Collectors.toSet());
        return requested.stream().filter(code -> !known.contains(code)).toList();
    }

    /**
     * Register #45 — compares the requisition's {@code BEHAVIOURAL} competencies against the
     * linked job profile's UCF competency list and names any present on the profile but missing on
     * the requisition. Read-only, warning-level: returns the gap, never throws — matches every
     * other soft business-rule check in this service ({@link #updateVerificationRequirements}'s
     * own reasoning on refusing only what is genuinely unsatisfiable). {@code LEADERSHIP}/
     * {@code TECHNICAL} entries have no job-profile-side source today and are never checked.
     */
    @Transactional(readOnly = true)
    public List<String> validateCompetencies(Requisition requisition) {
        if (requisition.getJobProfileId() == null || requisition.getJobProfileVersionNumber() == null) {
            return List.of();
        }
        JobProfileVersion version = jobProfileVersionRepository
                .findByJobProfileIdAndVersionNumber(requisition.getJobProfileId(), requisition.getJobProfileVersionNumber())
                .orElse(null);
        if (version == null || version.getUcfCompetencyProfile() == null) {
            return List.of();
        }
        List<RequisitionCompetency> competencies = requisition.getCompetencies();
        Set<String> onRequisition = (competencies == null ? List.<RequisitionCompetency>of() : competencies).stream()
                .filter(c -> c.getCategory() == CompetencyCategory.BEHAVIOURAL)
                .map(RequisitionCompetency::getCompetencyName)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return version.getUcfCompetencyProfile().stream()
                .map(JobProfileCompetencyRating::getCompetencyName)
                .filter(Objects::nonNull)
                .filter(name -> !onRequisition.contains(name))
                .toList();
    }

    /**
     * Register #48 — de-duplicates (preserving order, in case "first is lead" ever matters) and
     * rejects any id that does not resolve to a real user, the same way {@link
     * #rejectUnknownCheckTypes} refuses an unknown check code: an assignment that silently
     * references a deleted or mistyped user id is worse than refusing it outright.
     */
    private List<String> validateAndNormaliseRecruiterIds(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            // null, not List.of(): addChange() compares by equals, and an update that leaves this
            // unset must not report a change against an existing null — the same reason every
            // other optional field on this entity stays null rather than being defaulted to an
            // empty placeholder.
            return null;
        }
        List<String> deduped = new ArrayList<>(new LinkedHashSet<>(requested));
        List<String> unknown = deduped.stream().filter(id -> !userRepository.existsById(id)).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unknown recruiter user id(s): " + String.join(", ", unknown));
        }
        return deduped;
    }

    /** Roles that never belong on a requisition's team: candidates, internal applicants, the platform operator. */
    private static final Set<User.Role> NOT_ON_A_TEAM =
            Set.of(User.Role.APPLICANT, User.Role.EMPLOYEE, User.Role.PLATFORM_OWNER);

    private static boolean mayJoinTeam(User user) {
        return user.isEnabled() && user.getRole() != null && !NOT_ON_A_TEAM.contains(user.getRole());
    }

    /** Everyone who can be added to a requisition's team, by name. */
    public List<User> teamCandidates() {
        return userRepository.findAll().stream()
                .filter(RequisitionService::mayJoinTeam)
                .sorted(Comparator.comparing(User::getFirstName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(User::getLastName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
    }

    /**
     * De-duplicates the team and refuses anyone who cannot be added. People already on it are kept
     * without being re-checked, so a colleague who has since left does not block every later save.
     * Null when empty, for the reason given in {@link #validateAndNormaliseRecruiterIds}.
     */
    private List<String> validateTeam(List<String> current, List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return null;
        }
        List<String> team = new ArrayList<>(new LinkedHashSet<>(requested));
        List<String> refused = team.stream()
                .filter(id -> current == null || !current.contains(id))
                .filter(id -> userRepository.findById(id).filter(RequisitionService::mayJoinTeam).isEmpty())
                .toList();
        if (!refused.isEmpty()) {
            throw new IllegalArgumentException(
                    "These people cannot be added to the team: " + String.join(", ", refused));
        }
        return team;
    }

    /**
     * Change who is on the team, at any status. Separate from {@link #update} because that is closed
     * after DRAFT, while a team is usually settled once the requisition is approved.
     */
    public Requisition updateTeam(String id, List<String> teamMemberIds, String actorUserId) {
        Requisition requisition = requisitionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + id));
        List<String> before = requisition.getTeamMemberIds() == null ? List.of() : requisition.getTeamMemberIds();
        List<String> team = validateTeam(before, teamMemberIds);
        List<String> after = team == null ? List.of() : team;
        List<String> added = after.stream().filter(member -> !before.contains(member)).toList();
        List<String> removed = before.stream().filter(member -> !after.contains(member)).toList();
        if (added.isEmpty() && removed.isEmpty()) {
            return requisition;
        }

        requisition.setTeamMemberIds(team);
        Requisition saved = requisitionRepository.save(requisition);

        audit(actorUserId, "REQUISITION_TEAM_UPDATED", id, "Team changed"
                + (added.isEmpty() ? "" : "; added " + teamNames(added))
                + (removed.isEmpty() ? "" : "; removed " + teamNames(removed)));
        teamNotifier.membersAdded(saved, added);
        return saved;
    }

    private String teamNames(List<String> ids) {
        return ids.stream()
                .map(id -> userRepository.findById(id).map(User::getUsername).orElse(id))
                .collect(Collectors.joining(", "));
    }

    /** The people on the team, resolved to users. Accounts that no longer exist are left out. */
    public List<User> getTeam(String requisitionId) {
        Requisition requisition = requisitionRepository.findById(requisitionId)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + requisitionId));
        if (requisition.getTeamMemberIds() == null) {
            return List.of();
        }
        return requisition.getTeamMemberIds().stream()
                .map(userRepository::findById)
                .flatMap(Optional::stream)
                .toList();
    }

    /** Resolved names, not just ids, so the frontend can render who is assigned. */
    public List<User> getAssignedRecruiters(String requisitionId) {
        Requisition requisition = requisitionRepository.findById(requisitionId)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + requisitionId));
        List<String> ids = requisition.getAssignedRecruiterIds();
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream()
                .map(userRepository::findById)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
    }

    public void delete(String id) {
        delete(id, null);
    }

    public void delete(String id, String actorUserId) {
        // Read before the delete, so the entry says which requisition went rather than only its id.
        String description = requisitionRepository.findById(id)
                .map(r -> String.format("%s (%s)", r.getJobTitle(), r.getDepartment()))
                .orElse("unknown requisition");

        requisitionRepository.deleteById(id);

        audit(actorUserId, "REQUISITION_DELETED", id, "Requisition deleted: " + description);
    }

    public Requisition submit(String id) {
        return submit(id, null, null);
    }

    /**
     * Submit a requisition into its approval chain.
     *
     * <p>The first stage is now decided by the delegation matrix rather than always being HR, so a
     * requisition routes according to its value from the moment it is submitted.</p>
     */
    public Requisition submit(String id, String actorUserId, String actorName) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        if (req.getHrApproverId() == null) {
            // The department may have been given an HR Manager after this draft was created.
            req.setHrApproverId(resolveHrApprover(null, req.getDepartment()));
        }

        List<ApprovalStage> chain = delegationMatrixService.requiredChain(req);
        ApprovalStage firstStage = chain.get(0);
        String rationale = delegationMatrixService.routingRationale(req);
        req.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);
        // Any prior forward() assignment was scoped to the stage it was made during, which has
        // now ended — a fresh submission starts a new stage with no assignee until forwarded.
        req.setPendingApproverId(null);

        req.recordApproval(new RequisitionApproval(
                firstStage.name(), "SUBMIT", actorUserId, actorName, rationale));

        logger.info("Requisition {} submitted; chain={} ({})", id, chain, rationale);
        Requisition saved = requisitionRepository.save(req);

        notifyPendingStage(saved, firstStage);

        // The routing rationale is the governance content of this event: it states why the
        // requisition went where it went.
        audit(actorUserId, "REQUISITION_SUBMITTED", id,
                String.format("Submitted for approval by %s; routed to %s. %s",
                        actor(actorName),
                        firstStage.name(),
                        rationale));
        return saved;
    }

    public Requisition approve(String id) {
        return approve(id, null, null, null);
    }

    /**
     * Approve a requisition awaiting approval. HR approval is final, so this reaches APPROVED.
     */
    public Requisition approve(String id, String actorUserId, String actorName, String comment) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        ApprovalStage stage = delegationMatrixService.pendingStage(req);
        if (stage == null) {
            throw new IllegalStateException(
                    "Requisition is not awaiting approval (status: " + req.getStatus() + ")");
        }
        assertMayDecideHrStage(req, stage, actorUserId);

        RequisitionStatus previousStatus = req.getStatus();
        req.setStatus(RequisitionStatus.APPROVED);
        req.setPendingApproverId(null);
        req.recordApproval(new RequisitionApproval(
                stage.name(), "APPROVE", actorUserId, actorName, comment));
        stampApprovedAtIfNeeded(req);

        logger.info("Requisition {} approved at stage {} -> {}", id, stage, req.getStatus());
        Requisition saved = requisitionRepository.save(req);

        audit(actorUserId, "REQUISITION_APPROVED", id,
                String.format("Approved at %s stage by %s; status %s -> %s%s",
                        stage.name(), actor(actorName), previousStatus, req.getStatus(),
                        commentSuffix(comment)));
        teamNotifier.requisitionApproved(saved);
        return saved;
    }

    public Requisition reject(String id) {
        return reject(id, null, null, null);
    }

    public Requisition reject(String id, String actorUserId, String actorName, String comment) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        ApprovalStage stage = delegationMatrixService.pendingStage(req);
        assertMayDecideHrStage(req, stage, actorUserId);
        RequisitionStatus previousStatus = req.getStatus();
        req.setStatus(RequisitionStatus.REJECTED);
        req.setPendingApproverId(null);
        req.recordApproval(new RequisitionApproval(
                stage != null ? stage.name() : "UNKNOWN", "REJECT", actorUserId, actorName, comment));

        Requisition saved = requisitionRepository.save(req);

        audit(actorUserId, "REQUISITION_REJECTED", id,
                String.format("Rejected at %s stage by %s; status %s -> REJECTED%s",
                        stage != null ? stage.name() : "UNKNOWN", actor(actorName), previousStatus,
                        commentSuffix(comment)));
        return saved;
    }

    /**
     * Stamps the KPI clock's start — register #40 — the moment this requisition first enters
     * {@code APPROVED}. Never moves a clock that has already started.
     */
    private void stampApprovedAtIfNeeded(Requisition req) {
        if (req.getStatus() == RequisitionStatus.APPROVED && req.getApprovedAt() == null) {
            req.setApprovedAt(LocalDateTime.now());
        }
    }

    /**
     * Records that every position raised from this requisition has been filled — register #40.
     * Manual action (Phase 1, per the plan's recommendation): nothing in this codebase yet
     * aggregates job postings and accepted offers into a single filled/not-filled state, so this
     * is the honest buildable first pass rather than an automatic derivation.
     */
    public Requisition markFilled(String id, String actorUserId) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        if (req.getStatus() != RequisitionStatus.APPROVED) {
            throw new IllegalStateException(
                    "Only an approved requisition can be marked filled (status: " + req.getStatus() + ")");
        }
        if (req.getFilledAt() != null) {
            throw new IllegalStateException("Requisition " + id + " is already marked filled");
        }

        req.setFilledAt(LocalDateTime.now());
        Requisition saved = requisitionRepository.save(req);

        audit(actorUserId, "REQUISITION_FILLED", id,
                String.format("%s (%s) marked filled", saved.getJobTitle(), saved.getDepartment()));
        return saved;
    }

    /**
     * The approval stages this requisition must clear, for display alongside its timeline.
     */
    public List<ApprovalStage> requiredChain(Requisition requisition) {
        return delegationMatrixService.requiredChain(requisition);
    }

    public String routingRationale(Requisition requisition) {
        return delegationMatrixService.routingRationale(requisition);
    }

    /**
     * The stage this requisition is awaiting, or null if it is not in an approval state.
     *
     * <p>Exposed so a caller can show which link of {@link #requiredChain} is the live one without
     * mapping status back to stage itself — that mapping belongs to the delegation matrix, and a
     * second copy of it in the front end is how the two drift apart.
     */
    public ApprovalStage pendingStage(Requisition requisition) {
        return delegationMatrixService.pendingStage(requisition);
    }

    /**
     * Re-send the pending-approval notification without changing anything about the requisition's
     * status — register item #41. For when an approver's notification was missed or an approval has
     * simply sat for a while; recorded in the approval history so the timeline shows that a nudge
     * happened, distinct from an actual decision.
     */
    public Requisition resendApprovalNotification(String id, String actorUserId, String actorName) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        ApprovalStage stage = delegationMatrixService.pendingStage(req);
        if (stage == null) {
            throw new IllegalStateException(
                    "Requisition is not awaiting approval (status: " + req.getStatus() + ")");
        }

        notifyPendingStage(req, stage);
        req.recordApproval(new RequisitionApproval(stage.name(), "RESEND", actorUserId, actorName, null));
        Requisition saved = requisitionRepository.save(req);

        audit(actorUserId, "REQUISITION_APPROVAL_RESENT", id,
                String.format("Approval notification re-sent for %s stage by %s", stage.name(), actor(actorName)));
        return saved;
    }

    /**
     * Users holding the role required by the stage this requisition is currently awaiting — the
     * candidates a {@link #forwardApproval} may be forwarded to. Empty if the requisition is not
     * awaiting approval.
     */
    public List<User> eligibleApprovers(String id) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        ApprovalStage stage = delegationMatrixService.pendingStage(req);
        if (stage == null) {
            return List.of();
        }
        return userRepository.findByRole(roleForStage(stage));
    }

    /**
     * Assign the requisition's current pending stage to a specific approver, instead of leaving it
     * addressed to every holder of that role — register item #41.
     *
     * <p>The assignment only ever targets the stage that is pending right now. It is cleared the
     * moment that stage is cleared (by {@link #approve} or {@link #reject}) or restarted (by
     * {@link #submit}), rather than carried forward.</p>
     */
    public Requisition forwardApproval(String id, String newApproverId, String actorUserId, String actorName,
                                        String comment) {
        Requisition req = requisitionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Requisition not found: " + id));

        ApprovalStage stage = delegationMatrixService.pendingStage(req);
        if (stage == null) {
            throw new IllegalStateException(
                    "Requisition is not awaiting approval (status: " + req.getStatus() + ")");
        }

        // An HR Manager other than the assignee must not be able to forward the HR stage to
        // themselves and so take a decision that was assigned elsewhere. Recruiters and admins
        // forward for cover.
        assertMayDecideHrStage(req, stage, actorUserId);

        User newApprover = userRepository.findById(newApproverId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + newApproverId));
        if (newApprover.getRole() != roleForStage(stage)) {
            throw new IllegalArgumentException(String.format(
                    "%s does not hold the %s role required for this stage",
                    newApprover.getUsername(), stage.name()));
        }

        req.setPendingApproverId(newApproverId);
        if (stage == ApprovalStage.HR_MANAGER) {
            // Forwarding the HR stage hands over the HR decision itself, not just the notification:
            // the new HR Manager becomes the only one who may approve it.
            req.setHrApproverId(newApproverId);
        }
        req.recordApproval(new RequisitionApproval(stage.name(), "FORWARD", actorUserId, actorName, comment));
        Requisition saved = requisitionRepository.save(req);

        notificationService.notifyApprovalRequired(newApproverId, "Requisition", saved.getJobTitle());

        audit(actorUserId, "REQUISITION_APPROVAL_FORWARDED", id,
                String.format("Forwarded %s stage approval to %s by %s%s",
                        stage.name(), newApprover.getUsername(), actor(actorName), commentSuffix(comment)));
        return saved;
    }

    /**
     * Notify whoever should act next on a pending stage: the specifically forwarded approver if
     * one is assigned, otherwise every user holding the stage's required role — there is no
     * "who's responsible" rule to pick one of several role-holders from absent a forward.
     */
    private void notifyPendingStage(Requisition requisition, ApprovalStage stage) {
        if (stage == ApprovalStage.HR_MANAGER && requisition.getHrApproverId() != null) {
            notificationService.notifyApprovalRequired(
                    requisition.getHrApproverId(), "Requisition", requisition.getJobTitle());
            return;
        }
        if (requisition.getPendingApproverId() != null) {
            notificationService.notifyApprovalRequired(
                    requisition.getPendingApproverId(), "Requisition", requisition.getJobTitle());
            return;
        }
        for (User approver : userRepository.findByRole(roleForStage(stage))) {
            notificationService.notifyApprovalRequired(approver.getId(), "Requisition", requisition.getJobTitle());
        }
    }

    /**
     * The HR approver to store: the one asked for, validated, or else the department's designated
     * HR Manager. Null when neither is set, which leaves the HR stage open to every HR Manager, as
     * before this existed.
     */
    private String resolveHrApprover(String requested, String departmentName) {
        if (requested != null && !requested.isBlank()) {
            User user = userRepository.findById(requested)
                    .orElseThrow(() -> new IllegalArgumentException("HR approver not found: " + requested));
            if (user.getRole() != User.Role.HR_MANAGER) {
                throw new IllegalArgumentException(
                        user.getFirstName() + " " + user.getLastName() + " is not an HR Manager");
            }
            return requested;
        }
        if (departmentRepository == null || departmentName == null || departmentName.isBlank()) {
            return null;
        }
        return departmentRepository.findByName(departmentName)
                .map(com.arthmatic.shumelahire.entity.Department::getHrManagerId)
                .filter(id -> !id.isBlank())
                .orElse(null);
    }

    /**
     * Only the assigned HR Manager decides the HR stage. Other HR Managers can still see and browse
     * the requisition; they are refused here. ADMIN and EXECUTIVE are not HR Managers and keep the
     * authority they had. With no assignee, any HR Manager may decide, as before.
     */
    private void assertMayDecideHrStage(Requisition req, ApprovalStage stage, String actorUserId) {
        if (stage != ApprovalStage.HR_MANAGER || req.getHrApproverId() == null || actorUserId == null) {
            return;
        }
        boolean actorIsHrManager = userRepository.findById(actorUserId)
                .map(u -> u.getRole() == User.Role.HR_MANAGER)
                .orElse(false);
        if (actorIsHrManager && !actorUserId.equals(req.getHrApproverId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "This requisition is assigned to another HR Manager for approval. "
                            + "Ask them, or have it forwarded to you.");
        }
    }

    private static User.Role roleForStage(ApprovalStage stage) {
        return switch (stage) {
            case HR_MANAGER -> User.Role.HR_MANAGER;
        };
    }

    // -- Audit ----------------------------------------------------------------

    /**
     * Write an audit entry against the requisition, and never let an audit failure undo the change
     * that prompted it.
     *
     * <p>{@link AuditLogService#saveLog} rethrows as a {@code RuntimeException}, and this service is
     * {@code @Transactional} — so an unguarded call would abort an approval because its record could
     * not be written. Losing the entry is bad; silently reversing an approval the user was told
     * succeeded is worse. This mirrors the policy {@code AuditAspect} already documents.</p>
     *
     * <p>Always calls the five-argument overload. The four-argument
     * {@code saveLog(userId, action, entityType, details)} looks like this one and passes
     * {@code entityId = null}, which is why 402 of the 467 entries on the IDC tenant cannot be
     * traced back to the record they describe.</p>
     */
    private void audit(String actorUserId, String action, String requisitionId, String details) {
        try {
            auditLogService.saveLog(
                    actorUserId != null ? actorUserId : "SYSTEM",
                    action,
                    ENTITY_TYPE,
                    requisitionId,
                    details);
        } catch (Exception e) {
            logger.error("Audit entry {} for requisition {} was NOT written", action, requisitionId, e);
        }
    }

    private static String actor(String actorName) {
        return actorName != null && !actorName.isBlank() ? actorName : "an unidentified user";
    }

    private static String commentSuffix(String comment) {
        return comment != null && !comment.isBlank() ? ". Comment: " + comment : "";
    }

    private static String band(Requisition requisition) {
        if (requisition.getSalaryMin() == null && requisition.getSalaryMax() == null) {
            return "not stated";
        }
        return String.format("%s-%s",
                requisition.getSalaryMin() != null ? requisition.getSalaryMin().toPlainString() : "not stated",
                requisition.getSalaryMax() != null ? requisition.getSalaryMax().toPlainString() : "not stated");
    }

    private static void addChange(List<String> changes, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changes.add(String.format("%s %s -> %s", field, describe(before), describe(after)));
        }
    }

    /**
     * Amounts are compared by value, not by {@code equals}: {@code BigDecimal} treats 950000 and
     * 950000.00 as different objects, which would report an amendment that never happened.
     */
    private static void addAmountChange(List<String> changes, String field, BigDecimal before, BigDecimal after) {
        boolean same = (before == null && after == null)
                || (before != null && after != null && before.compareTo(after) == 0);
        if (!same) {
            changes.add(String.format("%s %s -> %s",
                    field,
                    before != null ? before.toPlainString() : "not stated",
                    after != null ? after.toPlainString() : "not stated"));
        }
    }

    private static String describe(Object value) {
        if (value == null) {
            return "not stated";
        }
        // Descriptions and justifications are rich-text HTML now; strip markup before truncating
        // so the cut lands on a visible character instead of slicing through a tag.
        String text = value.toString().replaceAll("<[^>]*>", "");
        // Descriptions and justifications run to paragraphs; an audit line must stay readable.
        return text.length() > 80 ? text.substring(0, 77) + "..." : text;
    }
}
