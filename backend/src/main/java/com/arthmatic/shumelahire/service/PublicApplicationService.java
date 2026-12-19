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
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.JobAdDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.shortlisting.CvTextExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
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
        return apply(request, cv, List.of());
    }

    public Result apply(PublicApplicationRequest request, MultipartFile cv,
                        List<MultipartFile> qualifications) throws IOException {
        validateCv(cv);
        List<MultipartFile> qualificationFiles = qualifications == null ? List.of()
                : qualifications.stream().filter(f -> f != null && !f.isEmpty()).toList();
        validateQualifications(qualificationFiles, cv.getSize());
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
        return file(applicant, job, request, cv, qualificationFiles, "PUBLIC_APPLICATION_SUBMITTED",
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
        validateCv(cv);
        List<MultipartFile> qualificationFiles = qualifications == null ? List.of()
                : qualifications.stream().filter(f -> f != null && !f.isEmpty()).toList();
        validateQualifications(qualificationFiles, cv.getSize());
        OpenJob job = resolveOpenJob(request.getJobId());

        Applicant applicant = applicantRepository.findById(applicantId)
                .orElseThrow(() -> new IllegalArgumentException("Your applicant profile could not be found."));
        if (applicationRepository.existsByApplicantIdAndJobPostingId(applicant.getId(), job.applyId())) {
            throw new DuplicateApplicationException("You have already applied for this position.");
        }

        overwrite(applicant, request);
        return file(applicant, job, request, cv, qualificationFiles, "APPLICATION_SUBMITTED",
                "Applied through the application form while signed in");
    }

    /** Everything after the applicant is settled: save them, store files, file the application. */
    private Result file(Applicant applicant, OpenJob job, PublicApplicationRequest request, MultipartFile cv,
                        List<MultipartFile> qualificationFiles, String auditAction, String auditNote)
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
        a.setRace(keep(a.getRace(), r.getEthnicity()));
        a.setGender(keep(a.getGender(), r.getGender()));
        a.setDisabilityStatus(keep(a.getDisabilityStatus(), r.getDisability()));
        if ("Yes".equals(r.getDisability())) {
            a.setDisabilityDetails(keep(a.getDisabilityDetails(), r.getDisabilityDetails()));
        }
        a.setNationality(keep(a.getNationality(), r.getNationality()));
        a.setHighestQualification(keep(a.getHighestQualification(), r.getHighestQualification()));
        a.setQualificationName(keep(a.getQualificationName(), r.getQualificationName()));
        a.setEducation(keep(a.getEducation(), r.getQualificationName()));
        a.setCurrentJobTitle(keep(a.getCurrentJobTitle(), r.getCurrentJobTitle()));
        a.setYearsInCurrentRole(keep(a.getYearsInCurrentRole(), r.getYearsInCurrentRole()));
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
        a.setRace(r.getEthnicity());
        a.setGender(r.getGender());
        a.setDisabilityStatus(r.getDisability());
        a.setDisabilityDetails("Yes".equals(r.getDisability()) ? blankToNull(r.getDisabilityDetails()) : null);
        a.setNationality(r.getNationality());
        a.setHighestQualification(r.getHighestQualification());
        a.setQualificationName(blankToNull(r.getQualificationName()));
        if (r.getQualificationName() != null && !r.getQualificationName().isBlank()) {
            a.setEducation(r.getQualificationName().trim());
        }
        a.setCurrentJobTitle(blankToNull(r.getCurrentJobTitle()));
        a.setYearsInCurrentRole(r.getYearsInCurrentRole());
        a.setDemographicsConsent(true);
        a.setDemographicsConsentDate(LocalDateTime.now());
        a.setUpdatedAt(LocalDateTime.now());
        return a;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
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
