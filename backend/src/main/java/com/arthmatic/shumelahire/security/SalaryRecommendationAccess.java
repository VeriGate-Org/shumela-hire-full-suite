package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.SalaryRecommendation;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.ApplicationJobPostingResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Whether a caller may see a given {@link SalaryRecommendation} — register item #59.
 * <p>
 * {@code SalaryRecommendationController}'s class-level {@code @PreAuthorize} already admits
 * {@code ADMIN}/{@code HR_MANAGER}/{@code RECRUITER}/{@code HIRING_MANAGER} to the read endpoints
 * (
 * {@code getAll}/{@code getById}/{@code getPendingReview}/{@code getPendingApproval}), and its own
 * approve/reject/return endpoints already deliberately exclude {@code RECRUITER}/
 * {@code HIRING_MANAGER} as a separation-of-duties control (see that class's javadoc) — the
 * decision-making half of the confidentiality concern is already handled.
 * <p>
 * What was still missing: nothing scopes a {@code HIRING_MANAGER}'s *visibility* — they could list
 * or fetch every salary recommendation tenant-wide, not only ones for requisitions they actually
 * manage. {@code RECRUITER}/{@code HR_MANAGER}/{@code ADMIN} keep full visibility by design, same
 * as {@link RequisitionAccess}'s own {@code STAFF_ROLES} — only {@code HIRING_MANAGER} is scoped.
 * <p>
 * A recommendation with no linked {@link Application} (raised before any candidate exists) is
 * invisible to a hiring manager — there is nothing to resolve ownership from.
 */
@Component("salaryRecommendationAccess")
public class SalaryRecommendationAccess {

    private static final Set<String> STAFF_ROLES = Set.of("ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_RECRUITER");

    private final RequisitionDataRepository requisitionRepository;
    private final ApplicationJobPostingResolver jobPostingResolver;
    private final UserDataRepository userRepository;

    public SalaryRecommendationAccess(RequisitionDataRepository requisitionRepository,
                                       ApplicationJobPostingResolver jobPostingResolver,
                                       UserDataRepository userRepository) {
        this.requisitionRepository = requisitionRepository;
        this.jobPostingResolver = jobPostingResolver;
        this.userRepository = userRepository;
    }

    public boolean isStaff(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(STAFF_ROLES::contains);
    }

    private String callerUserId(Authentication authentication) {
        String email = ActorEmail.of(authentication);
        if (email == null || email.isBlank()) {
            return null;
        }
        return userRepository.findByEmail(email).map(User::getId).orElse(null);
    }

    private boolean isHiringManagerForRequisition(Authentication authentication, String requisitionId) {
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

    /** Whether the caller may see this specific recommendation — staff by role, or the hiring
     *  manager of the requisition behind its (optional) linked application. */
    public boolean maySee(Authentication authentication, SalaryRecommendation recommendation) {
        if (isStaff(authentication)) {
            return true;
        }
        if (recommendation == null) {
            return false;
        }
        Application application = recommendation.getApplication();
        if (application == null || application.getId() == null) {
            return false;
        }

        JobPosting posting = jobPostingResolver.resolve(application).orElse(null);
        if (posting == null || posting.getRequisitionId() == null) {
            return false;
        }

        return isHiringManagerForRequisition(authentication, posting.getRequisitionId());
    }
}
