package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.OfferSummaryResponse;
import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ApprovalAuthority;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class OfferService {

  @Autowired private OfferDataRepository offerRepository;

  /**
   * Optional so a deployment with no retention policy is not a wiring failure, and so services
   * constructed directly in unit tests do not need it. Guarded at every call site.
   */
  @Autowired(required = false) private TalentPoolRetentionService talentPoolRetentionService;


  @Autowired private ApplicationDataRepository applicationRepository;

  @Autowired private ApplicantDataRepository applicantRepository;

  @Autowired private AuditLogService auditLogService;

  @Autowired private OwnWork ownWork;

  @Autowired private NotificationService notificationService;

  @Autowired private UserDataRepository userRepository;

  @Autowired private ApplicationLifecycleGuard applicationLifecycleGuard;

  // Constants for business rules
  /**
   * Total compensation above which an offer needs senior-management rather than manager sign-off.
   *
   * <p><b>R1,125,000</b>, which is 1.25x {@code SalaryRecommendationService}'s R900,000 base-salary
   * threshold. The two gates do the same thing — set {@code approvalLevelRequired} to 2 — and were
   * previously hard-coded independently at 150000 and 200000, which left a band where an offer was
   * flagged as high value and then approved by a manager anyway.
   *
   * <p>They now measure the same seniority through different lenses. This reads
   * {@code getTotalCompensation()}: base plus allowances, bonus and benefits, about 1.25x base for
   * a typical package. An appointment that trips the base-salary gate therefore trips this one too,
   * which is what makes the pair coherent rather than merely both configurable.
   *
   * <p>Initialised as well as annotated because this service is constructed directly in unit tests.
   */
  @Value("${shumelahire.approval.offer-high-value-threshold:1125000}")
  private BigDecimal highValueThreshold = new BigDecimal("1125000");
  private static final int DEFAULT_EXPIRY_DAYS = 7;
  private static final int MAX_NEGOTIATION_ROUNDS = 5;
  private static final int STALE_NEGOTIATION_HOURS = 48;

  // Core CRUD operations
  public Offer createOffer(String applicationId, Offer offerData, String createdBy) {
    Application application =
        applicationRepository
            .findById(applicationId)
            .orElseThrow(() -> new RuntimeException("Application not found"));

    // Validate application state. Re-expressed on PipelineStage rather than the coarser
    // ApplicationStatus: StatusStageAlignment collapses both Reference Check and Background Check
    // pipeline stages onto one ApplicationStatus.REFERENCE_CHECK, so the old check here admitted an
    // offer before background checks had actually cleared.
    applicationLifecycleGuard.requireStageWithin(application,
            PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION, "create an offer");

    // Set application and basic data
    offerData.setApplication(application);
    offerData.setCreatedBy(createdBy);
    offerData.setJobTitle(application.getJobTitle());
    offerData.setDepartment(application.getDepartment());

    // Set default expiry
    if (offerData.getOfferExpiryDate() == null) {
      offerData.setOfferExpiryDate(LocalDateTime.now().plusDays(DEFAULT_EXPIRY_DAYS));
    }

    // Determine approval requirements
    setApprovalRequirements(offerData);

    // Set probationary period based on offer type
    if (offerData.getProbationaryPeriodDays() == null) {
      offerData.setProbationaryPeriodDays(
          offerData.getOfferType().getDefaultProbationaryPeriodDays());
    }

    Offer savedOffer = offerRepository.save(offerData);

    auditLogService.logUserAction(
        createdBy,
        "OFFER_CREATED",
        "Offer", savedOffer.getId(),
        String.format(
            "Offer %s created for application %s", savedOffer.getOfferNumber(), applicationId));

    return savedOffer;
  }

  @Transactional(readOnly = true)
  public Optional<Offer> getOfferById(String id) {
    Optional<Offer> offer = offerRepository.findByIdWithDetails(id);
    offer.ifPresent(this::hydrateOffer);
    return offer;
  }

  @Transactional(readOnly = true)
  public List<Offer> getOffersByApplication(String applicationId) {
    List<Offer> offers = offerRepository.findActiveOffersByApplication(applicationId);
    hydrateOffers(offers);
    return offers;
  }

  @Transactional(readOnly = true)
  public List<Offer> getOffersByApplicant(String applicantId) {
    List<Offer> offers = offerRepository.findActiveOffersByApplicantId(applicantId);
    hydrateOffers(offers);
    return offers;
  }

  public Offer updateOffer(String id, Offer updateData, String updatedBy) {
    Offer existingOffer =
        offerRepository.findById(id).orElseThrow(() -> new RuntimeException("Offer not found"));

    if (!existingOffer.canBeEdited()) {
      throw new RuntimeException(
          "Offer cannot be edited in current status: " + existingOffer.getStatus());
    }

    // Update fields
    updateOfferFields(existingOffer, updateData);
    existingOffer.setUpdatedBy(updatedBy);

    // Re-evaluate approval requirements if compensation changed
    if (compensationChanged(existingOffer, updateData)) {
      setApprovalRequirements(existingOffer);
      // Reset to draft if significant changes made
      if (existingOffer.getStatus() != OfferStatus.DRAFT) {
        existingOffer.setStatus(OfferStatus.DRAFT);
        auditLogService.logUserAction(
            updatedBy,
            "OFFER_RESET_TO_DRAFT",
            "Offer", existingOffer.getId(),
            "Offer reset to draft due to significant changes");
      }
    }

    Offer savedOffer = offerRepository.save(existingOffer);

    auditLogService.logUserAction(updatedBy, "OFFER_UPDATED", "Offer", savedOffer.getId(), "Offer updated");

    return savedOffer;
  }

  // Status transition methods
  public Offer submitForApproval(String id, String submittedBy) {
    Offer offer = getOfferOrThrow(id);

    if (!offer.getStatus().canTransitionTo(OfferStatus.PENDING_APPROVAL)) {
      throw new RuntimeException(
          "Cannot submit offer for approval from status: " + offer.getStatus());
    }

    validateOfferForSubmission(offer);

    offer.setStatus(OfferStatus.PENDING_APPROVAL);
    offer.setUpdatedBy(submittedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        submittedBy,
        "OFFER_SUBMITTED_FOR_APPROVAL",
        "Offer", savedOffer.getId(),
        String.format("Offer %s submitted for approval", offer.getOfferNumber()));

    notifyApprovers(savedOffer);

    return savedOffer;
  }

  public Offer approveOffer(String id, String approvalNotes, String approvedBy) {
    Offer offer = getOfferOrThrow(id);

    if (!offer.canBeApproved()) {
      throw new RuntimeException(
          "Offer cannot be approved in current status: " + offer.getStatus());
    }

    // Validate approval authority
    validateApprovalAuthority(offer, approvedBy);

    offer.setStatus(OfferStatus.APPROVED);
    offer.setApprovedBy(approvedBy);
    offer.setApprovedAt(LocalDateTime.now());
    offer.setApprovalNotes(approvalNotes);
    offer.setUpdatedBy(approvedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        approvedBy,
        "OFFER_APPROVED",
        "Offer", savedOffer.getId(),
        String.format("Offer %s approved by user %s", offer.getOfferNumber(), approvedBy));

    notificationService.notifyApprovalGranted(
        offer.getCreatedBy(), "Offer", offer.getOfferNumber());

    return savedOffer;
  }

  /**
   * Refuses an offer ending that does not say why.
   *
   * <p>Register #126. All three endings read their reason out of a {@code Map<String, String>} with
   * no validation, and the reason is persisted and — for a rejection — emailed onward as the stated
   * reason for the decision. The approval panel was sending the literal {@code 'Rejected'} and the
   * offers page allowed a blank submit, so the field recorded a sentence nobody had written or
   * nothing at all.
   *
   * <p>Deliberately not applied to approve, negotiate or escalate: those notes are genuinely
   * optional, and none of them closes the offer.
   */
  private static void requireReasonForEnding(String action, String reason) {
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("A reason is required to " + action + " an offer.");
    }
  }

  public Offer rejectOffer(String id, String rejectionReason, String rejectedBy) {
    requireReasonForEnding("reject", rejectionReason);
    Offer offer = getOfferOrThrow(id);

    if (!offer.getStatus().canTransitionTo(OfferStatus.DRAFT)) {
      throw new RuntimeException("Cannot reject offer from status: " + offer.getStatus());
    }

    offer.setStatus(OfferStatus.DRAFT);
    offer.setRejectedBy(rejectedBy);
    offer.setRejectedAt(LocalDateTime.now());
    offer.setRejectionReason(rejectionReason);
    offer.setUpdatedBy(rejectedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        rejectedBy,
        "OFFER_REJECTED",
        "Offer", savedOffer.getId(),
        String.format("Offer %s rejected: %s", offer.getOfferNumber(), rejectionReason));

    notificationService.notifyApprovalDenied(
        offer.getCreatedBy(), "Offer", offer.getOfferNumber(), rejectionReason);

    return savedOffer;
  }

  /**
   * Record a change made to an offer after it has already moved past the normal edit window.
   *
   * <p>{@code OfferStatus.canBeEdited()} only permits {@code DRAFT}/{@code UNDER_NEGOTIATION} —
   * there was no path at all, logged or otherwise, to change an {@code APPROVED} or later offer.
   * This mirrors the shape of IDC's own Talent Acquisition Template Section D (aspect / reason /
   * signatures / date, all free text), which is why it records a described change rather than
   * reflecting over arbitrary {@link Offer} fields to mutate them.
   */
  public Offer amend(String id, String aspect, String before, String after, String reason,
                      String actorUserId, String actorName) {
    Offer offer = getOfferOrThrow(id);

    if (offer.getStatus().canBeEdited()) {
      throw new RuntimeException(
          "Offer can still be edited normally in status " + offer.getStatus()
              + " — use the normal update endpoint instead of amend()");
    }

    offer.recordAmendment(new OfferAmendment(aspect, before, after, reason, actorUserId, actorName));
    offer.setUpdatedBy(actorUserId);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        actorUserId,
        "OFFER_AMENDED",
        "Offer", savedOffer.getId(),
        String.format("Offer %s amended post-approval — %s: '%s' -> '%s'. Reason: %s",
            offer.getOfferNumber(), aspect, before, after, reason));

    return savedOffer;
  }

  public Offer sendOffer(String id, String sentBy) {
    Offer offer = getOfferOrThrow(id);

    if (!offer.canBeSent()) {
      throw new RuntimeException("Offer cannot be sent from status: " + offer.getStatus());
    }

    offer.setStatus(OfferStatus.SENT);
    offer.setOfferSentAt(LocalDateTime.now());
    offer.setUpdatedBy(sentBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        sentBy,
        "OFFER_SENT",
        "Offer", savedOffer.getId(),
        String.format("Offer %s sent to candidate", offer.getOfferNumber()));

    notificationService.notifyOfferExtended(savedOffer);

    if (talentPoolRetentionService != null
        && savedOffer.getApplication() != null
        && savedOffer.getApplication().getApplicant() != null) {
      talentPoolRetentionService.recordEngagement(
          savedOffer.getApplication().getApplicant().getId(), "offer extended");
    }

    return savedOffer;
  }

  public Offer withdrawOffer(String id, String withdrawalReason, String withdrawnBy) {
    requireReasonForEnding("withdraw", withdrawalReason);
    Offer offer = getOfferOrThrow(id);

    if (!offer.canBeWithdrawn()) {
      throw new RuntimeException("Offer cannot be withdrawn from status: " + offer.getStatus());
    }

    offer.setStatus(OfferStatus.WITHDRAWN);
    offer.setWithdrawnAt(LocalDateTime.now());
    offer.setRejectionReason(withdrawalReason);
    offer.setUpdatedBy(withdrawnBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        withdrawnBy,
        "OFFER_WITHDRAWN",
        "Offer", savedOffer.getId(),
        String.format("Offer %s withdrawn: %s", offer.getOfferNumber(), withdrawalReason));

    notificationService.notifyOfferWithdrawn(savedOffer);

    return savedOffer;
  }

  // Candidate response methods
  public Offer recordCandidateViewed(String id) {
    Offer offer = getOfferOrThrow(id);

    if (offer.getCandidateViewedAt() == null) {
      offer.setCandidateViewedAt(LocalDateTime.now());

      Offer savedOffer = offerRepository.save(offer);

      auditLogService.logSystemAction(
          "OFFER_VIEWED_BY_CANDIDATE",
          "Offer",
          String.format("Offer %s viewed by candidate", offer.getOfferNumber()));

      return savedOffer;
    }

    return offer;
  }

  public Offer acceptOffer(String id, String acceptedBy) {
    Offer offer = getOfferOrThrow(id);

    if (!offer.getStatus().canTransitionTo(OfferStatus.ACCEPTED)) {
      throw new RuntimeException("Offer cannot be accepted from status: " + offer.getStatus());
    }

    offer.setStatus(OfferStatus.ACCEPTED);
    offer.setAcceptedAt(LocalDateTime.now());
    offer.setCandidateResponseAt(LocalDateTime.now());
    offer.setUpdatedBy(acceptedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        acceptedBy,
        "OFFER_ACCEPTED",
        "Offer", savedOffer.getId(),
        String.format("Offer %s accepted by candidate", offer.getOfferNumber()));

    notificationService.notifyOfferAccepted(savedOffer);

    return savedOffer;
  }

  public Offer declineOffer(String id, String declineReason, String declinedBy) {
    requireReasonForEnding("decline", declineReason);
    Offer offer = getOfferOrThrow(id);

    if (!offer.getStatus().canTransitionTo(OfferStatus.DECLINED)) {
      throw new RuntimeException("Offer cannot be declined from status: " + offer.getStatus());
    }

    offer.setStatus(OfferStatus.DECLINED);
    offer.setDeclinedAt(LocalDateTime.now());
    offer.setCandidateResponseAt(LocalDateTime.now());
    offer.setRejectionReason(declineReason);
    offer.setUpdatedBy(declinedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        declinedBy,
        "OFFER_DECLINED",
        "Offer", savedOffer.getId(),
        String.format("Offer %s declined: %s", offer.getOfferNumber(), declineReason));

    notificationService.notifyOfferDeclined(savedOffer);

    return savedOffer;
  }

  // Negotiation methods
  public Offer startNegotiation(String id, String candidateCounterOffer, String initiatedBy) {
    Offer offer = getOfferOrThrow(id);

    if (!offer.canBeNegotiated()) {
      throw new RuntimeException("Offer cannot be negotiated from status: " + offer.getStatus());
    }

    offer.setStatus(OfferStatus.UNDER_NEGOTIATION);
    offer.setNegotiationStatus(NegotiationStatus.IN_PROGRESS);
    offer.setCandidateCounterOffer(candidateCounterOffer);
    offer.setNegotiationRounds(offer.getNegotiationRounds() + 1);
    offer.setLastNegotiationAt(LocalDateTime.now());
    offer.setCandidateResponseAt(LocalDateTime.now());
    offer.setUpdatedBy(initiatedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        initiatedBy,
        "NEGOTIATION_STARTED",
        "Offer", savedOffer.getId(),
        String.format(
            "Negotiation started for offer %s (Round %d)",
            offer.getOfferNumber(), offer.getNegotiationRounds()));

    notificationService.notifyOfferNegotiation(savedOffer);

    return savedOffer;
  }

  public Offer respondToNegotiation(
      String id, String companyResponse, NegotiationStatus newStatus, String respondedBy) {
    Offer offer = getOfferOrThrow(id);

    if (offer.getStatus() != OfferStatus.UNDER_NEGOTIATION) {
      throw new RuntimeException("Offer is not under negotiation");
    }

    if (offer.getNegotiationRounds() >= MAX_NEGOTIATION_ROUNDS) {
      throw new RuntimeException("Maximum negotiation rounds exceeded");
    }

    offer.setCompanyResponse(companyResponse);
    offer.setNegotiationStatus(newStatus);
    offer.setLastNegotiationAt(LocalDateTime.now());

    if (newStatus == NegotiationStatus.CANDIDATE_RESPONSE_PENDING) {
      offer.setNegotiationRounds(offer.getNegotiationRounds() + 1);
    }

    offer.setUpdatedBy(respondedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        respondedBy,
        "NEGOTIATION_RESPONSE",
        "Offer", savedOffer.getId(),
        String.format(
            "Company responded to negotiation for offer %s (Status: %s)",
            offer.getOfferNumber(), newStatus.getDisplayName()));

    return savedOffer;
  }

  public Offer escalateNegotiation(String id, String escalationReason, String escalatedBy) {
    Offer offer = getOfferOrThrow(id);

    offer.setNegotiationStatus(NegotiationStatus.ESCALATED);
    offer.setNegotiationNotes(escalationReason);
    offer.setLastNegotiationAt(LocalDateTime.now());
    offer.setUpdatedBy(escalatedBy);

    Offer savedOffer = offerRepository.save(offer);

    auditLogService.logUserAction(
        escalatedBy,
        "NEGOTIATION_ESCALATED",
        "Offer", savedOffer.getId(),
        String.format(
            "Negotiation escalated for offer %s: %s", offer.getOfferNumber(), escalationReason));

    return savedOffer;
  }

  // Version management
  public Offer createNewVersion(String originalOfferId, Offer updatedOfferData, String createdBy) {
    Offer originalOffer = getOfferOrThrow(originalOfferId);

    if (!originalOffer.getStatus().canTransitionTo(OfferStatus.SUPERSEDED)) {
      throw new RuntimeException(
          "Cannot create new version from status: " + originalOffer.getStatus());
    }

    // Create new version
    updatedOfferData.setApplication(originalOffer.getApplication());
    updatedOfferData.setVersion(originalOffer.getVersion() + 1);
    updatedOfferData.setSupersedesOfferId(originalOfferId);
    updatedOfferData.setCreatedBy(createdBy);

    Offer newOffer = offerRepository.save(updatedOfferData);

    // Update original offer
    originalOffer.setStatus(OfferStatus.SUPERSEDED);
    originalOffer.setSupersededByOfferId(newOffer.getId());
    originalOffer.setUpdatedBy(createdBy);
    offerRepository.save(originalOffer);

    auditLogService.logUserAction(
        createdBy,
        "OFFER_VERSION_CREATED",
        "Offer", newOffer.getId(),
        String.format(
            "New version %d created for offer %s",
            newOffer.getVersion(), originalOffer.getOfferNumber()));

    return newOffer;
  }

  // Search and analytics
  @Transactional(readOnly = true)
  public Page<Offer> searchOffers(
      OfferStatus status,
      OfferType offerType,
      NegotiationStatus negotiationStatus,
      String department,
      String jobTitle,
      BigDecimal minSalary,
      BigDecimal maxSalary,
      LocalDateTime startDate,
      LocalDateTime endDate,
      Pageable pageable,
      String ownerId) {
    Page<Offer> page = offerRepository.searchOffers(
        status,
        offerType,
        negotiationStatus,
        department,
        jobTitle,
        minSalary,
        maxSalary,
        startDate,
        endDate,
        ownerId == null ? pageable : OwnWork.EVERYTHING);
    if (ownerId != null) {
      page = OwnWork.page(page.getContent(), ownWork.offersOf(ownerId), pageable);
    }
    hydrateOffers(page.getContent());
    return page;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getOfferAnalytics(LocalDateTime startDate, LocalDateTime endDate) {
    Map<String, Object> analytics = new HashMap<>();

    // Status distribution
    List<Object[]> statusDistribution =
        offerRepository.getOfferStatusDistribution(startDate, endDate);
    analytics.put("statusDistribution", statusDistribution);

    // Type distribution
    List<Object[]> typeDistribution = offerRepository.getOfferTypeDistribution(startDate, endDate);
    analytics.put("typeDistribution", typeDistribution);

    // Acceptance rates
    Object[] acceptanceData = offerRepository.getAcceptanceRateData(startDate, endDate);
    analytics.put("acceptanceRate", acceptanceData);

    // Time metrics
    Double avgTimeToAcceptance =
        offerRepository.getAverageTimeToAcceptanceHours(startDate, endDate);
    analytics.put("averageTimeToAcceptanceHours", avgTimeToAcceptance);

    Double avgTimeToDecision = offerRepository.getAverageTimeToDecisionHours(startDate, endDate);
    analytics.put("averageTimeToDecisionHours", avgTimeToDecision);

    // Salary statistics
    List<Object[]> salaryByDepartment =
        offerRepository.getAverageSalaryByDepartment(startDate, endDate);
    analytics.put("averageSalaryByDepartment", salaryByDepartment);

    return analytics;
  }

  // Expiry management
  @Transactional(readOnly = true)
  public List<Offer> getExpiredOffers() {
    return offerRepository.findExpiredOffers(LocalDateTime.now());
  }

  @Transactional(readOnly = true)
  public List<Offer> getOffersNearExpiry(int hoursAhead) {
    LocalDateTime nearExpiryTime = LocalDateTime.now().plusHours(hoursAhead);
    return offerRepository.findOffersExpiringBetween(LocalDateTime.now(), nearExpiryTime);
  }

  public void processExpiredOffers() {
    List<Offer> expiredOffers = getExpiredOffers();

    for (Offer offer : expiredOffers) {
      if (offer.getStatus().canTransitionTo(OfferStatus.EXPIRED)) {
        offer.setStatus(OfferStatus.EXPIRED);
        offer.setUpdatedBy(null); // System process
        offerRepository.save(offer);

        auditLogService.logSystemAction(
            "OFFER_EXPIRED",
            "Offer",
            String.format("Offer %s expired automatically", offer.getOfferNumber()));

        notificationService.notifyOfferExpired(offer);
      }
    }
  }

  /**
   * Counts describing the whole offer set.
   *
   * <p>Reads every offer once and derives the figures from that single pass, so they are consistent
   * with each other. {@code getDashboardCounts} stays for its existing callers; this is the shape
   * the queue needs, and it is organised around expiry because that is the only hard clock in the
   * product.
   */
  @Transactional(readOnly = true)
  public OfferSummaryResponse summary() {
    return summary(null);
  }

  /** The same counts, over one person's own work when {@code ownerId} is given. */
  @Transactional(readOnly = true)
  public OfferSummaryResponse summary(String ownerId) {
    List<Offer> offers = offerRepository.findAll();
    if (ownerId != null) {
      offers = offers.stream().filter(ownWork.offersOf(ownerId)).toList();
    }
    return OfferSummaryResponse.from(offers, LocalDateTime.now());
  }

  // Dashboard queries
  @Transactional(readOnly = true)
  public Map<String, Long> getDashboardCounts() {
    Map<String, Long> counts = new HashMap<>();

    counts.put("pendingApproval", offerRepository.countPendingApproval());
    counts.put("nearExpiry", offerRepository.countNearExpiry(LocalDateTime.now().plusDays(7)));
    counts.put("activeNegotiations", offerRepository.countActiveNegotiations());
    counts.put(
        "recentAcceptances",
        offerRepository.countRecentAcceptances(LocalDateTime.now().minusDays(7)));

    return counts;
  }

  // ── Application/Applicant hydration ──────────────────────────────────────

  /**
   * Populates the Application and nested Applicant on each Offer.
   * DynamoDB stores these as foreign keys; this resolves them to full objects
   * so JSON serialisation includes candidate name, email, and job title.
   */
  private void hydrateOffers(List<Offer> offers) {
    if (offers == null || offers.isEmpty()) return;

    // Collect unique applicationIds from offers
    Set<String> appIds = offers.stream()
            .filter(o -> o.getApplication() != null && o.getApplication().getId() != null)
            .map(o -> o.getApplication().getId())
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    if (appIds.isEmpty()) return;

    // Batch-fetch applications
    Map<String, Application> appMap = new HashMap<>();
    for (String appId : appIds) {
      applicationRepository.findById(appId).ifPresent(app -> appMap.put(app.getId(), app));
    }

    // Collect unique applicantIds from fetched applications
    Set<String> applicantIds = appMap.values().stream()
            .filter(app -> app.getApplicant() != null && app.getApplicant().getId() != null)
            .map(app -> app.getApplicant().getId())
            .collect(Collectors.toSet());

    // Batch-fetch applicants
    Map<String, Applicant> applicantMap = new HashMap<>();
    for (String applicantId : applicantIds) {
      applicantRepository.findById(applicantId).ifPresent(a -> applicantMap.put(a.getId(), a));
    }

    // Wire applicants into applications, applications into offers
    for (Application app : appMap.values()) {
      if (app.getApplicant() != null && app.getApplicant().getId() != null) {
        Applicant fullApplicant = applicantMap.get(app.getApplicant().getId());
        if (fullApplicant != null) {
          app.setApplicant(fullApplicant);
        }
      }
    }
    for (Offer offer : offers) {
      if (offer.getApplication() != null && offer.getApplication().getId() != null) {
        Application fullApp = appMap.get(offer.getApplication().getId());
        if (fullApp != null) {
          offer.setApplication(fullApp);
        }
      }
    }
  }

  private void hydrateOffer(Offer offer) {
    if (offer != null) {
      hydrateOffers(List.of(offer));
    }
  }

  // Helper methods

  /**
   * Loads an offer for a state change, with its application and applicant resolved.
   *
   * <p>{@code findById} returns the association as a bare id-only stub. Every lifecycle method
   * below ends by notifying someone about the candidate, so without hydration those notifications
   * dereference a null applicant — after the new state has already been written. Hydrating here
   * rather than in each caller keeps the guarantee in one place.</p>
   */
  private Offer getOfferOrThrow(String id) {
    Offer offer =
        offerRepository
            .findById(id)
            .orElseThrow(() -> new RuntimeException("Offer not found with id: " + id));
    hydrateOffer(offer);
    return offer;
  }


  /**
   * Prompt every HR Manager who may approve this offer, on the same rule that puts it in their
   * approval queue. This used to notify the person who submitted it instead.
   */
  private void notifyApprovers(Offer offer) {
    int required = offer.getApprovalLevelRequired() == null ? 1 : offer.getApprovalLevelRequired();
    String title = offer.getJobTitle() == null
        ? offer.getOfferNumber() : offer.getJobTitle() + " (" + offer.getOfferNumber() + ")";
    for (User approver : userRepository.findByRole(User.Role.HR_MANAGER)) {
      if (ApprovalAuthority.levelOf(approver) >= required) {
        notificationService.notifyApprovalRequired(approver.getId(), "Offer", title);
      }
    }
  }

  private void setApprovalRequirements(Offer offer) {
    BigDecimal totalCompensation = offer.getTotalCompensation();

    if (totalCompensation.compareTo(highValueThreshold) > 0) {
      offer.setApprovalLevelRequired(2); // Senior management approval
    } else {
      offer.setApprovalLevelRequired(1); // Manager approval
    }
  }

  private void validateApprovalAuthority(Offer offer, String approverId) {
    // In a real system, this would check user permissions
    // For now, we'll assume the user has appropriate authority
  }

  private void validateOfferForSubmission(Offer offer) {
    if (offer.getBaseSalary() == null || offer.getBaseSalary().compareTo(BigDecimal.ZERO) <= 0) {
      throw new RuntimeException("Base salary is required and must be positive");
    }

    if (offer.getStartDate() == null) {
      throw new RuntimeException("Start date is required");
    }

    if (offer.getOfferType().requiresContractEndDate() && offer.getContractEndDate() == null) {
      throw new RuntimeException("Contract end date is required for this offer type");
    }
  }

  private void updateOfferFields(Offer existing, Offer updated) {
    // Position details
    if (updated.getDivision() != null) {
      existing.setDivision(updated.getDivision());
    }

    // Update compensation
    if (updated.getBaseSalary() != null) {
      existing.setBaseSalary(updated.getBaseSalary());
    }
    if (updated.getBonusEligible() != null) {
      existing.setBonusEligible(updated.getBonusEligible());
    }
    if (updated.getBonusTargetPercentage() != null) {
      existing.setBonusTargetPercentage(updated.getBonusTargetPercentage());
    }
    if (updated.getSigningBonus() != null) {
      existing.setSigningBonus(updated.getSigningBonus());
    }

    // Update benefits
    if (updated.getVacationDaysAnnual() != null) {
      existing.setVacationDaysAnnual(updated.getVacationDaysAnnual());
    }
    if (updated.getHealthInsurance() != null) {
      existing.setHealthInsurance(updated.getHealthInsurance());
    }

    // Update contract terms
    if (updated.getStartDate() != null) {
      existing.setStartDate(updated.getStartDate());
    }
    if (updated.getContractEndDate() != null) {
      existing.setContractEndDate(updated.getContractEndDate());
    }
    if (updated.getProbationaryPeriodDays() != null) {
      existing.setProbationaryPeriodDays(updated.getProbationaryPeriodDays());
    }
    if (updated.getAsrClauseApplicable() != null) {
      existing.setAsrClauseApplicable(updated.getAsrClauseApplicable());
    }
    if (updated.getAsrReviewYear() != null) {
      existing.setAsrReviewYear(updated.getAsrReviewYear());
    }

    // Update other fields as needed
    if (updated.getSpecialConditions() != null) {
      existing.setSpecialConditions(updated.getSpecialConditions());
    }
  }

  private boolean compensationChanged(Offer existing, Offer updated) {
    return updated.getBaseSalary() != null
        && !updated.getBaseSalary().equals(existing.getBaseSalary());
  }
}
