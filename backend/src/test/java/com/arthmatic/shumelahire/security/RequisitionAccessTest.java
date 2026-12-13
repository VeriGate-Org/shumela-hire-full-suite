package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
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
 * Before this guard existed, {@code ApplicationController.getApplicationDocuments} admitted every
 * {@code HIRING_MANAGER} by role alone — a hiring manager on one requisition could list, and once
 * byte-serving endpoints existed, download, the CV of a candidate on a requisition they have no
 * connection to. These cases pin the one real distinction: staff roles see everything, a hiring
 * manager only sees what they are named on.
 */
class RequisitionAccessTest {

    private RequisitionDataRepository requisitionRepository;
    private ApplicationDataRepository applicationRepository;
    private ApplicationJobPostingResolver jobPostingResolver;
    private UserDataRepository userRepository;
    private RequisitionAccess access;

    @BeforeEach
    void setUp() {
        requisitionRepository = mock(RequisitionDataRepository.class);
        applicationRepository = mock(ApplicationDataRepository.class);
        jobPostingResolver = mock(ApplicationJobPostingResolver.class);
        userRepository = mock(UserDataRepository.class);
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        access = new RequisitionAccess(requisitionRepository, applicationRepository, jobPostingResolver, userRepository);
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

    @Test
    @DisplayName("ADMIN, HR_MANAGER and RECRUITER see every application's documents regardless of requisition")
    void staffRolesSeeEverything() {
        assertTrue(access.maySeeApplicationDocuments(asStaff("ROLE_ADMIN"), "app-1"));
        assertTrue(access.maySeeApplicationDocuments(asStaff("ROLE_HR_MANAGER"), "app-1"));
        assertTrue(access.maySeeApplicationDocuments(asStaff("ROLE_RECRUITER"), "app-1"));
    }

    @Test
    @DisplayName("a hiring manager named on the requisition behind the application may see its documents")
    void hiringManagerOwningTheRequisitionIsAdmitted() {
        when(userRepository.findByEmail("manager@idc.co.za"))
                .thenReturn(Optional.of(user("user-42", "manager@idc.co.za")));

        Application application = new Application();
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        JobPosting posting = new JobPosting();
        posting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(posting));

        when(requisitionRepository.findById("req-1"))
                .thenReturn(Optional.of(requisitionWithHiringManager("user-42")));

        assertTrue(access.maySeeApplicationDocuments(asHiringManager("manager@idc.co.za"), "app-1"));
    }

    @Test
    @DisplayName("a hiring manager NOT named on the requisition is refused, not admitted by role alone")
    void hiringManagerNotOwningTheRequisitionIsRefused() {
        when(userRepository.findByEmail("other-manager@idc.co.za"))
                .thenReturn(Optional.of(user("user-99", "other-manager@idc.co.za")));

        Application application = new Application();
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        JobPosting posting = new JobPosting();
        posting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(posting));

        when(requisitionRepository.findById("req-1"))
                .thenReturn(Optional.of(requisitionWithHiringManager("user-42")));

        assertFalse(access.maySeeApplicationDocuments(asHiringManager("other-manager@idc.co.za"), "app-1"));
    }

    @Test
    @DisplayName("an unresolvable application, posting or requisition refuses rather than throws")
    void unresolvableChainRefusesRatherThanThrows() {
        when(applicationRepository.findById("ghost-app")).thenReturn(Optional.empty());

        assertFalse(access.maySeeApplicationDocuments(asHiringManager("manager@idc.co.za"), "ghost-app"));
    }

    @Test
    @DisplayName("a caller whose email resolves to no user is refused, not nulled through")
    void unknownCallerIsRefused() {
        assertFalse(access.isHiringManagerFor(asHiringManager("nobody@idc.co.za"), "req-1"));
    }
}
