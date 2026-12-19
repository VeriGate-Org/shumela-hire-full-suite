package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicantApplicationSummary;
import com.arthmatic.shumelahire.dto.ApplicantCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicantResponse;
import com.arthmatic.shumelahire.security.DemographicsAccess;
import org.springframework.security.core.Authentication;
import com.arthmatic.shumelahire.dto.ApplicantSummaryResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional
public class ApplicantService {

    private static final Logger logger = LoggerFactory.getLogger(ApplicantService.class);
    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024; // 10MB

    private final ApplicantDataRepository applicantRepository;
    private final DocumentDataRepository documentRepository;
    private final AuditLogService auditLogService;
    private final FileStorageService fileStorageService;
    private final UserDataRepository userRepository;
    private final ApplicationDataRepository applicationRepository;
    private final DemographicsAccess demographicsAccess;

    public ApplicantService(ApplicantDataRepository applicantRepository,
                           DocumentDataRepository documentRepository,
                           AuditLogService auditLogService,
                           FileStorageService fileStorageService,
                           UserDataRepository userRepository,
                           ApplicationDataRepository applicationRepository,
                           DemographicsAccess demographicsAccess) {
        this.applicantRepository = applicantRepository;
        this.documentRepository = documentRepository;
        this.demographicsAccess = demographicsAccess;
        this.auditLogService = auditLogService;
        this.fileStorageService = fileStorageService;
        this.userRepository = userRepository;
        this.applicationRepository = applicationRepository;
    }

    /**
     * Resolves the Applicant record backing a self-service action (applying,
     * viewing own applications/offers) taken by an authenticated Employee,
     * auto-provisioning one on first use.
     *
     * <p>Employee and Applicant are distinct entities (Employee.java vs
     * Applicant.java) — an Employee applying for an internal or external role
     * for the first time has no Applicant record yet. Rather than blocking
     * them, create a minimal one from their User profile, keyed by the same
     * email, so subsequent self-service calls resolve to the same Applicant
     * consistently. Applicants themselves are never auto-provisioned here —
     * a genuine Applicant account missing its profile is a real data problem
     * the caller should still surface as an error, not paper over.</p>
     */
    public String resolveOrCreateApplicantIdForEmployee(String email) {
        return applicantRepository.findByEmail(email)
                .map(Applicant::getId)
                .orElseGet(() -> {
                    User user = userRepository.findByEmail(email).orElse(null);
                    String firstName = user != null ? user.getFirstName() : "";
                    String lastName = user != null ? user.getLastName() : "";
                    Applicant applicant = new Applicant(firstName, lastName, email);
                    if (user != null) {
                        applicant.setUserId(user.getId());
                        applicant.setPhone(user.getPhone());
                    }
                    applicant.setSource("EMPLOYEE_SELF_SERVICE");
                    Applicant saved = applicantRepository.save(applicant);
                    logger.info("Auto-provisioned applicant profile {} for employee {}", saved.getId(), email);
                    return saved.getId();
                });
    }

    /**
     * Create a new applicant
     */
    public ApplicantResponse createApplicant(ApplicantCreateRequest request) {
        logger.info("Creating new applicant with email: {}", request.getEmail());

        // Check if email already exists
        if (applicantRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already exists: " + request.getEmail());
        }

        // Create new applicant
        Applicant applicant = new Applicant();
        applicant.setName(request.getName());
        applicant.setSurname(request.getSurname());
        applicant.setEmail(request.getEmail());
        applicant.setPhone(request.getPhone());
        applicant.setIdPassportNumber(request.getIdPassportNumber());
        applicant.setAddress(request.getAddress());
        applicant.setEducation(request.getEducation());
        applicant.setExperience(request.getExperience());
        applicant.setSkills(request.getSkills());
        // On create the applicant is supplying their own answers and there is nothing stored to
        // protect, so these are set directly. The guard belongs on update, where a redacted read
        // could otherwise be written back as nulls.
        applicant.setGender(request.getGender());
        applicant.setRace(request.getRace());
        applicant.setDisabilityStatus(request.getDisabilityStatus());
        applicant.setCitizenshipStatus(request.getCitizenshipStatus());
        applicant.setDemographicsConsent(request.getDemographicsConsent());
        if (Boolean.TRUE.equals(request.getDemographicsConsent())) {
            applicant.setDemographicsConsentDate(LocalDateTime.now());
        }

        Applicant savedApplicant = applicantRepository.save(applicant);

        // Log to audit
        auditLogService.logApplicantAction(savedApplicant.getId(), "CREATED", "APPLICANT",
                                          savedApplicant.getFullName());

        logger.info("Applicant created with ID: {}", savedApplicant.getId());

        return ApplicantResponse.fromEntity(savedApplicant);
    }

    /**
     * Update an existing applicant
     */
    public ApplicantResponse updateApplicant(String id, ApplicantCreateRequest request) {
        return updateApplicant(id, request, null);
    }

    /**
     * Update an applicant, preserving demographic fields this viewer could not see.
     *
     * @param viewer who is making the change; null means nobody is authenticated, so the
     *               demographic fields are left untouched
     */
    public ApplicantResponse updateApplicant(String id, ApplicantCreateRequest request,
                                             Authentication viewer) {
        logger.info("Updating applicant with ID: {}", id);

        Applicant applicant = findApplicantById(id);

        // Check if email change conflicts with existing email
        if (!applicant.getEmail().equals(request.getEmail()) &&
            applicantRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already exists: " + request.getEmail());
        }

        // Update fields
        applicant.setName(request.getName());
        applicant.setSurname(request.getSurname());
        applicant.setEmail(request.getEmail());
        applicant.setPhone(request.getPhone());
        // The same hazard as the demographics below, and the same answer.
        //
        // ApplicantResponse masks this field unconditionally, so every client that loads a profile
        // holds "*********1234" rather than the number. A form that posts back what it was handed —
        // which the applicant form does — therefore wrote the mask over the real value, and the real
        // value is not recoverable. Masking on read while accepting anything on write is not a risk
        // of data loss, it is a guarantee of it.
        //
        // A real ID or passport number contains no asterisk, so a masked value is unambiguous.
        if (!isMaskedIdNumber(request.getIdPassportNumber())) {
            applicant.setIdPassportNumber(request.getIdPassportNumber());
        }
        applicant.setAddress(request.getAddress());
        applicant.setEducation(request.getEducation());
        applicant.setExperience(request.getExperience());
        applicant.setSkills(request.getSkills());
        // Only a viewer who was shown these may change them.
        //
        // Redaction created this hazard: a recruiter opening a profile now receives nulls for the
        // four demographic fields, and saving the form would previously have written those nulls
        // over the applicant's real answers. Withholding data and then destroying it is worse than
        // the exposure being fixed, so an update from someone who could not see them leaves them
        // exactly as they were.
        if (demographicsAccess.mayView(viewer, applicant)) {
            applicant.setGender(request.getGender());
            applicant.setRace(request.getRace());
            applicant.setDisabilityStatus(request.getDisabilityStatus());
            applicant.setCitizenshipStatus(request.getCitizenshipStatus());
            applicant.setDemographicsConsent(request.getDemographicsConsent());
            // Stamp the date the first time consent is granted; a later edit that merely carries
            // consent=true forward must not overwrite when it was originally given.
            if (Boolean.TRUE.equals(request.getDemographicsConsent()) && applicant.getDemographicsConsentDate() == null) {
                applicant.setDemographicsConsentDate(LocalDateTime.now());
            }
        }

        Applicant updatedApplicant = applicantRepository.save(applicant);

        // Log to audit
        auditLogService.logApplicantAction(updatedApplicant.getId(), "UPDATED", "APPLICANT",
                                          updatedApplicant.getFullName());

        logger.info("Applicant updated with ID: {}", updatedApplicant.getId());

        return ApplicantResponse.fromEntity(
                updatedApplicant, demographicsAccess.mayView(viewer, updatedApplicant));
    }

    /**
     * Fetch an applicant, deciding demographic disclosure for this viewer.
     *
     * <p>The no-argument overload below withholds them. Every caller that has an authenticated
     * viewer should use this one; the other exists for internal paths where there is nobody to
     * disclose to.
     */
    @Transactional(readOnly = true)
    public ApplicantResponse getApplicant(String id, Authentication viewer) {
        Applicant applicant = findApplicantById(id);
        return ApplicantResponse.fromEntity(applicant, demographicsAccess.mayView(viewer, applicant));
    }

    /**
     * Search applicants, deciding demographic disclosure per record.
     *
     * <p>Consent is per applicant, so disclosure is decided per row rather than once for the page —
     * an applicant who refused is withheld even from HR, on the same page as one who did not.
     */
    @Transactional(readOnly = true)
    public Page<ApplicantResponse> searchApplicants(String searchTerm, Pageable pageable,
                                                    Authentication viewer) {
        return searchApplicantEntities(searchTerm, pageable)
                .map(applicant -> ApplicantResponse.fromEntity(
                        applicant, demographicsAccess.mayView(viewer, applicant)));
    }

    /**
     * Get applicant by ID, with demographics withheld.
     *
     * <p>Prefer the overload taking an {@code Authentication}: this one cannot tell who is asking.
     */
    @Transactional(readOnly = true)
    public ApplicantResponse getApplicant(String id) {
        Applicant applicant = findApplicantById(id);
        return ApplicantResponse.fromEntity(applicant);
    }

    /**
     * This applicant's application history, summarised.
     *
     * <p>Answers the question the applicant record could never answer on its own: has this person
     * been here before, and what happened. The underlying link is not new — {@code Application}
     * stores an {@code applicantId} and DynamoDB indexes it as
     * {@code GSI4 (APP_APPLICANT#{applicantId})} — it simply had no route to a client.
     *
     * <p>Throws if the applicant does not exist, so a mistyped id is a 404 rather than an empty
     * history that reads as "never applied".
     *
     * <p><b>One query, one applicant.</b> Do not call this per row to decorate a list: on the
     * DynamoDB backend {@code findByApplicantIdOrderBySubmittedAtDesc} reads every matching item,
     * and {@code countByApplicantId} is that same read followed by {@code .size()} — so a page of
     * twenty applicants would be twenty full index reads. A list-level count needs either a batch
     * endpoint or a maintained counter on the applicant; neither is built here.
     */
    public ApplicantApplicationSummary getApplicationSummary(String applicantId) {
        findApplicantById(applicantId);

        List<com.arthmatic.shumelahire.entity.Application> applications =
                applicationRepository.findByApplicantIdOrderBySubmittedAtDesc(applicantId);

        return ApplicantApplicationSummary.from(applications);
    }

    /**
     * The largest batch {@link #getApplicationSummaries} will accept.
     *
     * <p>Each id costs one index read, so an unbounded list is both slow and a denial-of-service
     * shape. A hundred is five pages of twenty, which is more than any list view needs at once.
     */
    public static final int MAX_SUMMARY_BATCH = 100;

    /**
     * Application summaries for several applicants at once, keyed by applicant id.
     *
     * <p>Exists so a list view can show application history without issuing one request per row.
     * Follows the batch shape already used by
     * {@code GET /api/background-checks/summary?applicationIds=...}.
     *
     * <p><b>This is one round trip, not one read.</b> Server-side it is still a GSI query per
     * applicant, because {@code findByApplicantIdOrderBySubmittedAtDesc} reads every matching item.
     * That is an acceptable trade for a page of twenty and a poor one for a pool of four hundred.
     * The durable fix is a maintained counter on the applicant record — {@code applicationCount},
     * {@code lastAppliedAt}, {@code hiredEver}, written on the application write path — which would
     * make list decoration free. This endpoint is the stopgap that unblocks the screens now.
     *
     * <p>Unlike the single-applicant call, this does <b>not</b> verify that each id is a real
     * applicant: doing so would double the reads and defeat the point. Ids come from a list the
     * caller has already loaded. An id with no applications returns a zeroed summary rather than
     * being dropped, so the caller can always look up every id it asked about.
     *
     * @throws IllegalArgumentException if more than {@link #MAX_SUMMARY_BATCH} ids are requested,
     *                                  rather than silently truncating the answer
     */
    public Map<String, ApplicantApplicationSummary> getApplicationSummaries(List<String> applicantIds) {
        if (applicantIds == null || applicantIds.isEmpty()) {
            return Map.of();
        }

        List<String> distinctIds = applicantIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();

        if (distinctIds.size() > MAX_SUMMARY_BATCH) {
            throw new IllegalArgumentException(
                    "Too many applicant ids: " + distinctIds.size() + ", maximum is " + MAX_SUMMARY_BATCH);
        }

        Map<String, ApplicantApplicationSummary> summaries = new LinkedHashMap<>();
        for (String applicantId : distinctIds) {
            summaries.put(applicantId, ApplicantApplicationSummary.from(
                    applicationRepository.findByApplicantIdOrderBySubmittedAtDesc(applicantId)));
        }
        return summaries;
    }

    /**
     * Counts describing the whole applicant base.
     *
     * <p>Reads every applicant id and every application once, then groups. That is deliberately not
     * the shape {@link #getApplicationSummaries} uses: the batch answers "these twenty people" and
     * costs one index read each, which is right for decorating a page and wrong for a figure about
     * everybody. Here the cost is two scans regardless of how many applicants there are.
     *
     * <p>Ids rather than {@code applicantRepository.count()} so that "never applied" is a set
     * difference. A subtraction would go negative whenever an application outlives the applicant it
     * belongs to, and the clamp that hides it would report a data fault as a healthy tenant.
     */
    public ApplicantSummaryResponse summary() {
        Set<String> registeredIds = applicantRepository.findAll().stream()
                .map(Applicant::getId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());

        return ApplicantSummaryResponse.from(registeredIds, applicationRepository.findAll());
    }

    /**
     * Upload document for applicant
     */
    public Document uploadDocument(String applicantId, String applicationId, DocumentType type,
                                 MultipartFile file) throws IOException {
        logger.info("Uploading {} document for applicant: {}", type, applicantId);

        // Validate file
        validateFile(file);

        Applicant applicant = findApplicantById(applicantId);

        // Store file
        String fileUrl = fileStorageService.store(file);

        // Create document record
        Document document = new Document();
        document.setApplicant(applicant);
        document.setApplicationId(applicationId);
        document.setType(type);
        document.setFilename(file.getOriginalFilename());
        document.setUrl(fileUrl);
        document.setFileSize(file.getSize());
        document.setContentType(file.getContentType());

        Document savedDocument = documentRepository.save(document);

        // Log to audit
        auditLogService.logApplicantAction(applicantId, "DOCUMENT_UPLOADED", "APPLICANT",
                                          type + ": " + file.getOriginalFilename());

        logger.info("Document uploaded with ID: {}", savedDocument.getId());

        return savedDocument;
    }

    /** A stored document's bytes, with what a browser needs to show or save it. */
    public record DocumentFile(byte[] bytes, String filename, String contentType) {}

    /**
     * One of the applicant's own profile documents.
     *
     * <p>The profile listed documents with a "view" control and nothing behind it: the only
     * download endpoint is per application and restricted to staff and the people a requisition
     * is shared with, so a candidate could upload a file and never open it again.
     */
    public DocumentFile downloadDocument(String applicantId, String documentId) throws IOException {
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found: " + documentId));
        if (document.getApplicant() == null || !applicantId.equals(document.getApplicant().getId())) {
            throw new IllegalArgumentException("Document does not belong to applicant");
        }
        byte[] bytes = fileStorageService.download(document.getUrl());
        auditLogService.logApplicantAction(applicantId, "DOCUMENT_DOWNLOADED", "APPLICANT",
                document.getType() + ": " + document.getFilename());
        return new DocumentFile(bytes, document.getFilename(), document.getContentType());
    }

    /**
     * Delete document
     */
    public void deleteDocument(String applicantId, String documentId) {
        logger.info("Deleting document {} for applicant: {}", documentId, applicantId);

        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found: " + documentId));

        if (!document.getApplicant().getId().equals(applicantId)) {
            throw new IllegalArgumentException("Document does not belong to applicant");
        }

        // Delete file from storage
        try {
            fileStorageService.delete(document.getUrl());
        } catch (Exception e) {
            logger.warn("Failed to delete file from storage: {}", document.getUrl(), e);
        }

        // Delete document record
        documentRepository.deleteById(document.getId());

        // Log to audit
        auditLogService.logApplicantAction(applicantId, "DOCUMENT_DELETED", "APPLICANT",
                                          document.getType() + ": " + document.getFilename());

        logger.info("Document deleted: {}", documentId);
    }

    /**
     * Get documents for applicant
     */
    @Transactional(readOnly = true)
    public List<Document> getApplicantDocuments(String applicantId) {
        return documentRepository.findByApplicantIdOrderByUploadedAtDesc(applicantId);
    }

    /**
     * Search applicants, with demographics withheld.
     *
     * <p>Prefer the overload taking an {@code Authentication}: this one cannot tell who is asking,
     * so it discloses nothing.
     */
    @Transactional(readOnly = true)
    public Page<ApplicantResponse> searchApplicants(String searchTerm, Pageable pageable) {
        return searchApplicantEntities(searchTerm, pageable).map(ApplicantResponse::fromEntity);
    }

    private Page<Applicant> searchApplicantEntities(String searchTerm, Pageable pageable) {
        if (searchTerm != null && !searchTerm.trim().isEmpty()) {
            return applicantRepository.findBySearchTerm(searchTerm, pageable);
        }
        return applicantRepository.findAll(pageable);
    }

    // Helper methods

    private Applicant findApplicantById(String id) {
        return applicantRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Applicant not found: " + id));
    }

    private void validateFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File size exceeds 10MB limit");
        }

        String contentType = file.getContentType();
        if (contentType == null || (!contentType.equals("application/pdf") &&
                                   !contentType.startsWith("application/vnd.openxmlformats-officedocument.wordprocessingml") &&
                                   !contentType.equals("application/msword"))) {
            throw new IllegalArgumentException("Only PDF and Word documents are supported");
        }
    }
    /**
     * Whether an incoming ID number is the masked form this API hands out on read.
     *
     * <p>{@code ApplicantResponse} renders the number as asterisks plus its last four digits. No
     * real South African ID or passport number contains an asterisk, so the test is exact rather
     * than heuristic — and erring toward "masked" is the safe direction: the worst case is that an
     * update leaves a number unchanged, rather than destroying one.
     */
    static boolean isMaskedIdNumber(String value) {
        return value != null && value.indexOf('*') >= 0;
    }

}
