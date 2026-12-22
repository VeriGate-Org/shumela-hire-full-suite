package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.ApplicationJobPostingResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Whether a caller may reach a requisition, or the documents of an application filed against it.
 *
 * <p>{@code ApplicationController.getApplicationDocuments} admitted {@code HIRING_MANAGER} by role
 * alone — any hiring manager could list, and once a byte-serving endpoint exists, download, the
 * CV of a candidate on a requisition they have no connection to. {@link #maySeeApplicationDocuments}
 * is the guard that was missing: staff roles that handle every application still can, a hiring
 * manager only can when {@link Requisition#getHiringManagerId()} names them.
 *
 * <p>Ownership is resolved via {@link ApplicationJobPostingResolver}, the component that already
 * exists because {@code application.getJobPosting()} silently returns null on DynamoDB — reading
 * the relation directly here would reintroduce that exact defect for this guard.
 *
 * <p>Referenced from {@code @PreAuthorize} by bean name, same idiom as {@link ApplicantAccess}.
 */
@Component("requisitionAccess")
public class RequisitionAccess {

    /** Roles that may see any application's documents, regardless of requisition ownership. */
    private static final Set<String> STAFF_ROLES = Set.of(
            "ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_RECRUITER", "ROLE_HR_ADMINISTRATOR");

    /** Roles that read requisitions at any status. */
    private static final Set<String> ALL_STATUS_ROLES = Set.of(
            "ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_RECRUITER", "ROLE_HIRING_MANAGER", "ROLE_EXECUTIVE");

    private final RequisitionDataRepository requisitionRepository;
    private final ApplicationDataRepository applicationRepository;
    private final ApplicationJobPostingResolver jobPostingResolver;
    private final UserDataRepository userRepository;

    public RequisitionAccess(RequisitionDataRepository requisitionRepository,
                              ApplicationDataRepository applicationRepository,
                              ApplicationJobPostingResolver jobPostingResolver,
                              UserDataRepository userRepository) {
        this.requisitionRepository = requisitionRepository;
        this.applicationRepository = applicationRepository;
        this.jobPostingResolver = jobPostingResolver;
        this.userRepository = userRepository;
    }

    /** Whether this caller holds a role that handles every application's documents. */
    public boolean isStaff(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(STAFF_ROLES::contains);
    }

    /**
     * Whether this caller reads requisitions only once they are approved.
     *
     * <p>True for an HR Administrator, who needs one to prepare a job posting and has no part in
     * raising or approving it. Somebody who also holds a wider role keeps the wider view.
     */
    public static boolean seesOnlyApproved(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        Set<String> held = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(java.util.stream.Collectors.toSet());
        return held.contains("ROLE_HR_ADMINISTRATOR") && held.stream().noneMatch(ALL_STATUS_ROLES::contains);
    }

    /** Whether this requisition is one the caller may read, given {@link #seesOnlyApproved}. */
    public static boolean mayRead(Authentication authentication, Requisition requisition) {
        return !seesOnlyApproved(authentication)
                || requisition.getStatus() == Requisition.RequisitionStatus.APPROVED;
    }

    /** The caller's own user id, resolved by the email on their token. Empty if unresolvable. */
    private String callerUserId(Authentication authentication) {
        String email = ActorEmail.of(authentication);
        if (email == null || email.isBlank()) {
            return null;
        }
        return userRepository.findByEmail(email).map(User::getId).orElse(null);
    }

    /** Whether the caller is the hiring manager named on this requisition. */
    public boolean isHiringManagerFor(Authentication authentication, String requisitionId) {
        if (requisitionId == null || requisitionId.isBlank()) {
            return false;
        }
        String userId = callerUserId(authentication);
        if (userId == null) {
            return false;
        }
        return requisitionRepository.findById(requisitionId)
                .map(Requisition::getHiringManagerId)
                .map(userId::equals)
                .orElse(false);
    }

    /** Whether the caller may reach this requisition at all — staff by role, or its hiring manager. */
    public boolean maySeeRequisition(Authentication authentication, String requisitionId) {
        return isStaff(authentication) || isHiringManagerFor(authentication, requisitionId);
    }

    /**
     * Whether the caller may see — or download — the documents of this application.
     *
     * <p>Staff by role. Otherwise, only a hiring manager named on the requisition behind the
     * application's job posting. Returns false for an application, posting, or requisition that
     * does not resolve, so a probe for a valid id learns nothing from the difference between
     * "not yours" and "not there".
     */
    public boolean maySeeApplicationDocuments(Authentication authentication, String applicationId) {
        if (isStaff(authentication)) {
            return true;
        }
        if (applicationId == null || applicationId.isBlank()) {
            return false;
        }

        Application application = applicationRepository.findById(applicationId).orElse(null);
        if (application == null) {
            return false;
        }

        JobPosting posting = jobPostingResolver.resolve(application).orElse(null);
        if (posting == null || posting.getRequisitionId() == null) {
            return false;
        }

        return isHiringManagerFor(authentication, posting.getRequisitionId());
    }
}
