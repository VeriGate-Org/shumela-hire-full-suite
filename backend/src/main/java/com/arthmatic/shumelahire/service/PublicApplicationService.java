package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicationCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.dto.PublicApplicationRequest;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.entity.JobAd;
import com.arthmatic.shumelahire.entity.JobAdStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.RightToWorkStatus;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.JobAdDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.shortlisting.CvTextExtractor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Files an application from the public application form — no account needed.
 *
 * <p>The candidate is identified by email within the tenant. A first-time candidate gets a new
 * {@link Applicant} record with no linked user; if they register later with the same email,
 * {@link ApplicantRegistrationService} links that record to the new account so the application
 * shows up in their portal.</p>
 *
 * <p>Nobody is signed in here, so the form must never be able to change an existing candidate's
 * profile: when the email already belongs to an applicant, the form only fills fields that are
 * still empty. Everything specific to this application (the CV, how they heard about us, their
 * privacy consent) is stored against the application itself.</p>
 */
@Service
public class PublicApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(PublicApplicationService.class);

    /** Same limit as the signed-in CV upload. */
    static final long MAX_CV_BYTES = 10L * 1024 * 1024;

    /** Formats whose text the screening pipeline can read, plus legacy Word. */
    static final Set<String> ACCEPTED_CV_TYPES = Set.of(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/rtf",
            "text/rtf",
            "text/plain");

    static final Set<String> ACCEPTED_CV_EXTENSIONS = Set.of("pdf", "doc", "docx", "rtf", "txt");

    /** Certificates are often scans, so images are accepted alongside documents. */
    static final Set<String> ACCEPTED_QUALIFICATION_EXTENSIONS = Set.of("pdf", "doc", "docx", "jpg", "jpeg", "png");

    static final Set<String> ACCEPTED_QUALIFICATION_TYPES = Set.of(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "image/jpeg",
            "image/png");

    static final int MAX_QUALIFICATION_FILES = 5;

    /** Everything arrives in one request; spring.servlet.multipart.max-request-size is 15 MB. */
    static final long MAX_TOTAL_UPLOAD_BYTES = 14L * 1024 * 1024;

    private final JobAdDataRepository jobAdRepository;
    private final JobPostingDataRepository jobPostingRepository;
    private final ApplicantDataRepository applicantRepository;
    private final ApplicationDataRepository applicationRepository;
    private final ApplicationService applicationService;
    private final DocumentDataRepository documentRepository;
    private final StorageService storageService;
    private final CvTextExtractor cvTextExtractor;
    private final AuditLogService auditLogService;

    public PublicApplicationService(JobAdDataRepository jobAdRepository,
                                    JobPostingDataRepository jobPostingRepository,
                                    ApplicantDataRepository applicantRepository,
                                    ApplicationDataRepository applicationRepository,
                                    ApplicationService applicationService,
                                    DocumentDataRepository documentRepository,
                                    StorageService storageService,
                                    CvTextExtractor cvTextExtractor,
                                    AuditLogService auditLogService) {
        this.jobAdRepository = jobAdRepository;
        this.jobPostingRepository = jobPostingRepository;
        this.applicantRepository = applicantRepository;
        this.applicationRepository = applicationRepository;
        this.applicationService = applicationService;
        this.documentRepository = documentRepository;
        this.storageService = storageService;
        this.cvTextExtractor = cvTextExtractor;
        this.auditLogService = auditLogService;
    }

    /** The job is not open for applications (unpublished, closed or not found). */
    public static class JobNotOpenException extends RuntimeException {
        public JobNotOpenException(String message) { super(message); }
    }

    /** This email has already applied for this job. */
    public static class DuplicateApplicationException extends RuntimeException {
        public DuplicateApplicationException(String message) { super(message); }
    }

    /** What the confirmation screen needs. */
    public record Result(String applicationId, String referenceNumber, String jobTitle, boolean hasAccount) {}

    public Result apply(PublicApplicationRequest request, MultipartFile cv) throws IOException {
        return apply(request, cv, List.of(), null);
    }

    public Result apply(PublicApplicationRequest request, MultipartFile cv,
                        List<MultipartFile> qualifications) throws IOException {
        return apply(request, cv, qualifications, null);
    }

    public Result apply(PublicApplicationRequest request, MultipartFile cv,
                        List<MultipartFile> qualifications, MultipartFile rightToWorkProof) throws IOException {
        validateCv(cv);
        List<MultipartFile> qualificationFiles = qualifications == null ? List.of()
                : qualifications.stream().filter(f -> f != null && !f.isEmpty()).toList();
        validateQualifications(qualificationFiles, cv.getSize());
        RightToWorkStatus rightToWorkStatus = parseRightToWorkStatus(request.getRightToWorkStatus());
        validateRightToWorkProof(rightToWorkStatus, rightToWorkProof);
        OpenJob job = resolveOpenJob(request.getJobId());

        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        Optional<Applicant> existing = applicantRepository.findByEmail(email);

        // Checked before anything is stored, so a repeat submission leaves no orphaned CV behind.
        if (existing.isPresent()
                && applicationRepository.existsByApplicantIdAndJobPostingId(existing.get().getId(), job.applyId())) {
            throw new DuplicateApplicationException(
                    "You have already applied for this position with this email address.");
        }

        Applicant applicant = existing
                .map(a -> fillBlanks(a, request))
                .orElseGet(() -> newApplicant(email, request));
        return file(applicant, job, request, cv, qualificationFiles, rightToWorkProof, "PUBLIC_APPLICATION_SUBMITTED",
                "Applied without signing in; " + (existing.isPresent() ? "existing" : "new") + " applicant");
    }

    /**
     * The same form, submitted by a signed-in applicant for themselves. The applicant comes from
     * the session, never from the payload, and the email on the form is ignored in favour of the
     * account's. Unlike the guest path, the answers are theirs to change, so they replace what the
     * profile held — that is how a signed-in candidate keeps their profile up to date.
     */
    public Result applyAsApplicant(String applicantId, PublicApplicationRequest request, MultipartFile cv,
                                   List<MultipartFile> qualifications) throws IOException {
        return applyAsApplicant(applicantId, request, cv, qualifications, null);
    }

    public Result applyAsApplicant(String applicantId, PublicApplicationRequest request, MultipartFile cv,
                                   List<MultipartFile> qualifications, MultipartFile rightToWorkProof) throws IOException {
        validateCv(cv);
        List<MultipartFile> qualificationFiles = qualifications == null ? List.of()
                : qualifications.stream().filter(f -> f != null && !f.isEmpty()).toList();
        validateQualifications(qualificationFiles, cv.getSize());
        RightToWorkStatus rightToWorkStatus = parseRightToWorkStatus(request.getRightToWorkStatus());
        validateRightToWorkProof(rightToWorkStatus, rightToWorkProof);
        OpenJob job = resolveOpenJob(request.getJobId());

        Applicant applicant = applicantRepository.findById(applicantId)
                .orElseThrow(() -> new IllegalArgumentException("Your applicant profile could not be found."));
        if (applicationRepository.existsByApplicantIdAndJobPostingId(applicant.getId(), job.applyId())) {
            throw new DuplicateApplicationException("You have already applied for this position.");
        }

        overwrite(applicant, request);
        return file(applicant, job, request, cv, qualificationFiles, rightToWorkProof, "APPLICATION_SUBMITTED",
                "Applied through the application form while signed in");
    }

    /** Everything after the applicant is settled: save them, store files, file the application. */
    private Result file(Applicant applicant, OpenJob job, PublicApplicationRequest request, MultipartFile cv,
                        List<MultipartFile> qualificationFiles, MultipartFile rightToWorkProof,
                        String auditAction, String auditNote)
            throws IOException {
        applicant = applicantRepository.save(applicant);

        String key = storageService.store(cv, "cvs/" + applicant.getId());

        ApplicationCreateRequest create = new ApplicationCreateRequest();
        create.setApplicantId(applicant.getId());
        create.setJobAdId(job.applyId());
        create.setJobTitle(job.title());
        create.setDepartment(job.department());
        create.setApplicationSource("EXTERNAL");
        create.setReferralSource(request.getReferralSource());
        create.setPrivacyConsentAt(LocalDateTime.now());
        ApplicationResponse application = applicationService.submitApplication(create);

        saveCvDocument(applicant, application.getId(), cv, key);
        for (MultipartFile qualification : qualificationFiles) {
            saveQualificationDocument(applicant, application.getId(), qualification);
        }
        if (rightToWorkProof != null && !rightToWorkProof.isEmpty()) {
            saveRightToWorkProofDocument(applicant, application.getId(), rightToWorkProof);
        }

        auditLogService.logUserAction(applicant.getId(), auditAction, "APPLICATION", application.getId(),
                String.format("%s for %s (job %s); %d qualification document(s)",
                        auditNote, job.title(), job.applyId(), qualificationFiles.size()));
        logger.info("Application {} filed for applicant {} on job {} via the application form",
                application.getId(), applicant.getId(), job.applyId());

        String reference = application.getReferenceNumber() != null ? application.getReferenceNumber()
                : ApplicationReference.of(application.getId(), LocalDateTime.now());
        return new Result(application.getId(), reference, job.title(), applicant.getUserId() != null);
    }

    // ── Job ────────────────────────────────────────────────────────────────

    /**
     * The id under which the application is filed, and the title and department to show. Apply
     * links carry the posting id (falling back to the advert's own id), the same value the
     * signed-in flow files as {@code jobPostingId}.
     */
    record OpenJob(String applyId, String title, String department) {}

    OpenJob resolveOpenJob(String jobId) {
        Optional<JobAd> ad = jobAdRepository.findByJobPostingId(jobId).or(() -> jobAdRepository.findById(jobId));
        if (ad.isPresent()) {
            JobAd jobAd = ad.get();
            if (jobAd.getStatus() != JobAdStatus.PUBLISHED) {
                throw new JobNotOpenException("This position is no longer accepting applications.");
            }
            LocalDate closing = jobAd.getClosingDate();
            if (closing != null && closing.isBefore(LocalDate.now())) {
                throw new JobNotOpenException("Applications for this position closed on " + closing + ".");
            }
            return new OpenJob(jobId, jobAd.getTitle(), jobAd.getDepartment());
        }

        Optional<JobPosting> posting = jobPostingRepository.findById(jobId);
        if (posting.isPresent()) {
            if (!posting.get().isPublic()) {
                throw new JobNotOpenException("This position is no longer accepting applications.");
            }
            return new OpenJob(jobId, posting.get().getTitle(), posting.get().getDepartment());
        }

        throw new JobNotOpenException("We could not find the position you are applying for.");
    }

    // ── CV ─────────────────────────────────────────────────────────────────

    static void validateCv(MultipartFile cv) {
        if (cv == null || cv.isEmpty()) {
            throw new IllegalArgumentException("Please attach your CV.");
        }
        if (cv.getSize() > MAX_CV_BYTES) {
            throw new IllegalArgumentException("Your CV is larger than the 10 MB limit.");
        }
        String name = cv.getOriginalFilename() == null ? "" : cv.getOriginalFilename();
        int dot = name.lastIndexOf('.');
        String extension = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        String type = cv.getContentType();
        boolean typeOk = type == null || type.isBlank() || ACCEPTED_CV_TYPES.contains(type)
                || "application/octet-stream".equals(type);
        if (!ACCEPTED_CV_EXTENSIONS.contains(extension) || !typeOk) {
            throw new IllegalArgumentException("Upload your CV as a PDF, Word document (doc, docx), RTF or text file.");
        }
    }

    static void validateQualifications(List<MultipartFile> files, long cvBytes) {
        if (files.size() > MAX_QUALIFICATION_FILES) {
            throw new IllegalArgumentException(
                    "Attach at most " + MAX_QUALIFICATION_FILES + " qualification documents.");
        }
        long total = cvBytes;
        for (MultipartFile file : files) {
            String name = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
            String type = file.getContentType();
            boolean typeOk = type == null || type.isBlank() || ACCEPTED_QUALIFICATION_TYPES.contains(type)
                    || "application/octet-stream".equals(type);
            if (!ACCEPTED_QUALIFICATION_EXTENSIONS.contains(extensionOf(name)) || !typeOk) {
                throw new IllegalArgumentException(
                        name + ": upload qualifications as a PDF, Word document or image (jpg, png).");
            }
            if (file.getSize() > MAX_CV_BYTES) {
                throw new IllegalArgumentException(name + " is larger than the 10 MB limit.");
            }
            total += file.getSize();
        }
        if (total > MAX_TOTAL_UPLOAD_BYTES) {
            throw new IllegalArgumentException(
                    "Your CV and qualification documents together are larger than 14 MB.");
        }
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    // ── Right to work (register #55) ─────────────────────────────────────────

    /** Null-safe: a missing or unrecognised value fails closed, into "a document is required",
     *  the same side bean validation (@NotBlank/@Pattern on the DTO) should already have caught
     *  before this is ever reached from a real request. */
    static RightToWorkStatus parseRightToWorkStatus(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return RightToWorkStatus.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Every status except birthright SA citizenship needs a document — permanent residency
     *  permit, work visa, naturalisation certificate, or asylum permit — before the application
     *  may be filed. Mirrors {@link #validateQualifications}'s shape and accepted file types. */
    static void validateRightToWorkProof(RightToWorkStatus status, MultipartFile proof) {
        if (status == RightToWorkStatus.SOUTH_AFRICAN_CITIZEN) return;
        if (proof == null || proof.isEmpty()) {
            throw new IllegalArgumentException(
                    "A supporting document (work permit, permanent residency permit, naturalisation "
                            + "certificate, or asylum permit) is required for your declared citizenship / "
                            + "right-to-work status.");
        }
        String name = proof.getOriginalFilename() == null ? "file" : proof.getOriginalFilename();
        String type = proof.getContentType();
        boolean typeOk = type == null || type.isBlank() || ACCEPTED_QUALIFICATION_TYPES.contains(type)
                || "application/octet-stream".equals(type);
        if (!ACCEPTED_QUALIFICATION_EXTENSIONS.contains(extensionOf(name)) || !typeOk) {
            throw new IllegalArgumentException(
                    name + ": upload your right-to-work document as a PDF, Word document or image (jpg, png).");
        }
        if (proof.getSize() > MAX_CV_BYTES) {
            throw new IllegalArgumentException(name + " is larger than the 10 MB limit.");
        }
    }

    /** Stored as RIGHT_TO_WORK_PROOF (register #55), the one document type covering every
     *  non-citizen status — see {@link DocumentType#RIGHT_TO_WORK_PROOF}. */
    private void saveRightToWorkProofDocument(Applicant applicant, String applicationId, MultipartFile file)
            throws IOException {
        String key = storageService.store(file, "right-to-work/" + applicant.getId());

        Applicant ref = new Applicant();
        ref.setId(applicant.getId());

        Document document = new Document();
        document.setApplicant(ref);
        document.setApplicationId(applicationId);
        document.setType(DocumentType.RIGHT_TO_WORK_PROOF);
        document.setFilename(file.getOriginalFilename());
        document.setUrl(key);
        document.setFileSize(file.getSize());
        document.setContentType(file.getContentType());
        document.setUploadedAt(LocalDateTime.now());
        documentRepository.save(document);
    }

    /** Stored as QUALIFICATION (register #54), the same type a signed-in candidate's upload gets. */
    private void saveQualificationDocument(Applicant applicant, String applicationId, MultipartFile file)
            throws IOException {
        String key = storageService.store(file, "qualifications/" + applicant.getId());

        Applicant ref = new Applicant();
        ref.setId(applicant.getId());

        Document document = new Document();
        document.setApplicant(ref);
        document.setApplicationId(applicationId);
        document.setType(DocumentType.QUALIFICATION);
        document.setFilename(file.getOriginalFilename());
        document.setUrl(key);
        document.setFileSize(file.getSize());
        document.setContentType(file.getContentType());
        document.setUploadedAt(LocalDateTime.now());
        documentRepository.save(document);
    }

    private void saveCvDocument(Applicant applicant, String applicationId, MultipartFile cv, String key) {
        String text = null;
        try {
            text = cvTextExtractor.extract(cv.getBytes(), cv.getOriginalFilename(), cv.getContentType());
        } catch (Exception e) {
            // An unreadable CV is still a CV — a recruiter can open it.
            logger.warn("Could not extract text from CV for application {}: {}", applicationId, e.getMessage());
        }

        Applicant ref = new Applicant();
        ref.setId(applicant.getId());

        Document document = new Document();
        document.setApplicant(ref);
        document.setApplicationId(applicationId);
        document.setType(DocumentType.CV);
        document.setFilename(cv.getOriginalFilename());
        document.setUrl(key);
        document.setFileSize(cv.getSize());
        document.setContentType(cv.getContentType());
        document.setUploadedAt(LocalDateTime.now());
        document.setExtractedText(text);
        documentRepository.save(document);
    }

    // ── Applicant ──────────────────────────────────────────────────────────

    private Applicant newApplicant(String email, PublicApplicationRequest r) {
        Applicant a = new Applicant();
        a.setEmail(email);
        a.setName(r.getFirstName().trim());
        a.setSurname(r.getLastName().trim());
        a.setSource("PUBLIC_APPLICATION");
        a.setCreatedAt(LocalDateTime.now());
        return fillBlanks(a, r);
    }

    /** Copies form answers onto the applicant, never replacing a value that is already there. */
    static Applicant fillBlanks(Applicant a, PublicApplicationRequest r) {
        a.setName(keep(a.getName(), r.getFirstName()));
        a.setSurname(keep(a.getSurname(), r.getLastName()));
        a.setAlternativeEmail(keep(a.getAlternativeEmail(), lower(r.getAlternativeEmail())));
        a.setPhone(keep(a.getPhone(), r.getMobilePhone()));
        a.setHomePhone(keep(a.getHomePhone(), r.getHomePhone()));
        a.setIdPassportNumber(keep(a.getIdPassportNumber(), r.getIdPassportNumber()));
        a.setCitizenshipStatus(keep(a.getCitizenshipStatus(), citizenshipStatus(r)));
        a.setWorkPermitStatus(keep(a.getWorkPermitStatus(), r.getWorkPermit()));
        if (a.getRightToWorkStatus() == null) {
            a.setRightToWorkStatus(parseRightToWorkStatus(r.getRightToWorkStatus()));
        }
        a.setRace(keep(a.getRace(), r.getEthnicity()));
        a.setGender(keep(a.getGender(), r.getGender()));
        a.setDisabilityStatus(keep(a.getDisabilityStatus(), r.getDisability()));
        if ("Yes".equals(r.getDisability())) {
            a.setDisabilityDetails(keep(a.getDisabilityDetails(), r.getDisabilityDetails()));
        }
        a.setNationality(keep(a.getNationality(), r.getNationality()));
        a.setHighestQualification(keep(a.getHighestQualification(), r.getHighestQualification()));
        a.setQualificationName(keep(a.getQualificationName(), r.getQualificationName()));
        a.setEducation(keep(a.getEducation(), toEducationJson(qualificationTitle(r))));
        a.setCurrentJobTitle(keep(a.getCurrentJobTitle(), r.getCurrentJobTitle()));
        a.setYearsInCurrentRole(keep(a.getYearsInCurrentRole(), r.getYearsInCurrentRole()));
        a.setExperience(keep(a.getExperience(),
                toExperienceJson(yearsInCurrentRoleLowerBound(r.getYearsInCurrentRole()))));
        a.setSkills(keep(a.getSkills(), toSkillsJson(r.getSkills())));
        if (a.getDemographicsConsent() == null) {
            // The statutory questions are answered under the privacy statement they just accepted.
            a.setDemographicsConsent(true);
            a.setDemographicsConsentDate(LocalDateTime.now());
        }
        a.setUpdatedAt(LocalDateTime.now());
        return a;
    }

    /** The signed-in path: the form is the candidate's own and its answers replace the profile's. */
    static Applicant overwrite(Applicant a, PublicApplicationRequest r) {
        a.setName(r.getFirstName().trim());
        a.setSurname(r.getLastName().trim());
        a.setAlternativeEmail(blankToNull(lower(r.getAlternativeEmail())));
        a.setPhone(r.getMobilePhone());
        a.setHomePhone(blankToNull(r.getHomePhone()));
        a.setIdPassportNumber(r.getIdPassportNumber().trim());
        a.setCitizenshipStatus(citizenshipStatus(r));
        a.setWorkPermitStatus(blankToNull(r.getWorkPermit()));
        a.setRightToWorkStatus(parseRightToWorkStatus(r.getRightToWorkStatus()));
        a.setRace(r.getEthnicity());
        a.setGender(r.getGender());
        a.setDisabilityStatus(r.getDisability());
        a.setDisabilityDetails("Yes".equals(r.getDisability()) ? blankToNull(r.getDisabilityDetails()) : null);
        a.setNationality(r.getNationality());
        a.setHighestQualification(r.getHighestQualification());
        a.setQualificationName(blankToNull(r.getQualificationName()));
        a.setEducation(toEducationJson(qualificationTitle(r)));
        a.setCurrentJobTitle(blankToNull(r.getCurrentJobTitle()));
        a.setYearsInCurrentRole(r.getYearsInCurrentRole());
        a.setExperience(toExperienceJson(yearsInCurrentRoleLowerBound(r.getYearsInCurrentRole())));
        a.setSkills(toSkillsJson(r.getSkills()));
        a.setDemographicsConsent(true);
        a.setDemographicsConsentDate(LocalDateTime.now());
        a.setUpdatedAt(LocalDateTime.now());
        return a;
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * The qualification title the shortlisting scoring engine can actually read.
     *
     * <p>{@code qualificationName} (the free-text degree title, e.g. "BCom Accounting") is the
     * richer signal when the candidate filled it in; {@code highestQualification} (the required
     * dropdown, e.g. "Bachelors Degree") is always present and is itself recognised by
     * {@code CandidateScoring.classifyDegree}'s substring matching, so it is a safe fallback.
     */
    static String qualificationTitle(PublicApplicationRequest r) {
        if (r.getQualificationName() != null && !r.getQualificationName().isBlank()) {
            return r.getQualificationName().trim();
        }
        return r.getHighestQualification();
    }

    /**
     * {@code Applicant.education} as {@code CandidateScoring.parseHighestEducation} actually reads
     * it — a JSON array of objects carrying a {@code degree} field. The qualification used to be
     * stored as a bare string, which that parser cannot read at all: it isn't a JSON array, so
     * every public applicant's Education dimension silently scored 0% rather than reflecting what
     * they actually hold.
     */
    static String toEducationJson(String degreeTitle) {
        if (degreeTitle == null || degreeTitle.isBlank()) return null;
        try {
            return MAPPER.writeValueAsString(List.of(Map.of("degree", degreeTitle)));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Maps the public form's "Total years in current job title" bucket to a conservative numeric
     * estimate — the lower bound of the range, since {@code CandidateScoring.experience} already
     * caps the ratio at 1.0 once the requirement is met, so under-crediting near a boundary is the
     * safer failure mode than over-crediting. This is a stand-in for total professional
     * experience, not a measurement of it: someone who changed roles recently after a long career
     * will be understated. There is no better field to use without adding a new question.
     */
    static Integer yearsInCurrentRoleLowerBound(String bucket) {
        if (bucket == null) return null;
        return switch (bucket) {
            case "0 - 1 year" -> 0;
            case "1 - 2 years" -> 1;
            case "2 - 4 years" -> 2;
            case "4 - 6 years" -> 4;
            case "6 - 8 years" -> 6;
            case "8 - 10 years" -> 8;
            case "10+ years" -> 10;
            default -> null;
        };
    }

    /**
     * {@code Applicant.experience} as {@code CandidateScoring.parseExperienceYears} reads it once
     * it accepts a {@code totalYears} entry — see that method for why a date range can't be
     * derived from this form's own "years in current role" bucket.
     */
    static String toExperienceJson(Integer totalYears) {
        if (totalYears == null) return null;
        try {
            return MAPPER.writeValueAsString(List.of(Map.of("totalYears", totalYears)));
        } catch (Exception e) {
            return null;
        }
    }

    /** {@code Applicant.skills} as {@code CandidateScoring.parseSkills} reads it — a plain JSON
     *  array of strings. Null (not an empty array) when the candidate added none, so {@code keep}
     *  in {@link #fillBlanks} doesn't overwrite a value already on file with nothing. */
    static String toSkillsJson(List<String> skills) {
        if (skills == null || skills.isEmpty()) return null;
        try {
            return MAPPER.writeValueAsString(skills);
        } catch (Exception e) {
            return null;
        }
    }

    /** In the vocabulary the candidate profile already uses. */
    static String citizenshipStatus(PublicApplicationRequest r) {
        if ("Yes".equals(r.getSaCitizenOrPermanentResident())) return "South African or permanent resident";
        if ("Yes".equals(r.getWorkPermit())) return "Work permit";
        return "Foreign national";
    }

    private static String keep(String current, String incoming) {
        if (current != null && !current.isBlank()) return current;
        if (incoming == null || incoming.isBlank()) return current;
        return incoming.trim();
    }

    private static String lower(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }
}
