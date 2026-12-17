package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.SalaryRecommendation;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.ApplicationJobPostingResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Register #59: {@code SalaryRecommendationController}'s class-level role check alone let a
 * HIRING_MANAGER list or fetch every salary recommendation tenant-wide. These cases pin the same
 * distinction {@link RequisitionAccess} already proved necessary for application documents:
 * staff (ADMIN/HR_MANAGER/RECRUITER) see everything, a hiring manager only sees recommendations
 * tied to requisitions they're named on — and nothing, for one with no linked application at all.
 */
class SalaryRecommendationAccessTest {

    private RequisitionDataRepository requisitionRepository;
    private ApplicationJobPostingResolver jobPostingResolver;
    private UserDataRepository userRepository;
    private SalaryRecommendationAccess access;

    @BeforeEach
    void setUp() {
        requisitionRepository = mock(RequisitionDataRepository.class);
        jobPostingResolver = mock(ApplicationJobPostingResolver.class);
        userRepository = mock(UserDataRepository.class);
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        access = new SalaryRecommendationAccess(requisitionRepository, jobPostingResolver, userRepository);
    }

    private static Authentication asStaff(String role) {
        return new UsernamePasswordAuthenticationToken("someone", "n/a",
                List.of(new SimpleGrantedAuthority(role)));
    }

    private static Authentication asHiringManager(String email) {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("email", email)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        return new UsernamePasswordAuthenticationToken(jwt, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_HIRING_MANAGER")));
    }

    private static User user(String id, String email) {
        User user = new User();
        user.setId(id);
        user.setEmail(email);
        return user;
    }

    private static Requisition requisitionWithHiringManager(String hiringManagerId) {
        Requisition requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setHiringManagerId(hiringManagerId);
        return requisition;
    }

    private static SalaryRecommendation recommendationWithApplication(String applicationId) {
        SalaryRecommendation recommendation = new SalaryRecommendation();
        recommendation.setId("rec-1");
        if (applicationId != null) {
            Application application = new Application();
            application.setId(applicationId);
            recommendation.setApplication(application);
        }
        return recommendation;
    }

    @Test
    @DisplayName("ADMIN, HR_MANAGER and RECRUITER see every recommendation regardless of requisition")
    void staffRolesSeeEverything() {
        SalaryRecommendation recommendation = recommendationWithApplication(null);
        assertTrue(access.maySee(asStaff("ROLE_ADMIN"), recommendation));
        assertTrue(access.maySee(asStaff("ROLE_HR_MANAGER"), recommendation));
        assertTrue(access.maySee(asStaff("ROLE_RECRUITER"), recommendation));
    }

    @Test
    @DisplayName("a hiring manager named on the requisition behind the linked application may see it")
    void hiringManagerOwningTheRequisitionIsAdmitted() {
        when(userRepository.findByEmail("manager@idc.co.za"))
                .thenReturn(Optional.of(user("user-42", "manager@idc.co.za")));

        SalaryRecommendation recommendation = recommendationWithApplication("app-1");

        JobPosting posting = new JobPosting();
        posting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(recommendation.getApplication())).thenReturn(Optional.of(posting));

        when(requisitionRepository.findById("req-1"))
                .thenReturn(Optional.of(requisitionWithHiringManager("user-42")));

        assertTrue(access.maySee(asHiringManager("manager@idc.co.za"), recommendation));
    }

    @Test
    @DisplayName("a hiring manager NOT named on the requisition is refused, not admitted by role alone")
    void hiringManagerNotOwningTheRequisitionIsRefused() {
        when(userRepository.findByEmail("other-manager@idc.co.za"))
                .thenReturn(Optional.of(user("user-99", "other-manager@idc.co.za")));

        SalaryRecommendation recommendation = recommendationWithApplication("app-1");

        JobPosting posting = new JobPosting();
        posting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(recommendation.getApplication())).thenReturn(Optional.of(posting));

        when(requisitionRepository.findById("req-1"))
                .thenReturn(Optional.of(requisitionWithHiringManager("user-42")));

        assertFalse(access.maySee(asHiringManager("other-manager@idc.co.za"), recommendation));
    }

    @Test
    @DisplayName("a recommendation with no linked application is invisible to a hiring manager — nothing to resolve ownership from")
    void recommendationWithNoApplicationIsRefusedToHiringManager() {
        SalaryRecommendation recommendation = recommendationWithApplication(null);

        assertFalse(access.maySee(asHiringManager("manager@idc.co.za"), recommendation));
    }

    @Test
    @DisplayName("a null recommendation (not found) refuses rather than throwing")
    void nullRecommendationRefusesRatherThanThrows() {
        assertFalse(access.maySee(asHiringManager("manager@idc.co.za"), null));
    }
}
