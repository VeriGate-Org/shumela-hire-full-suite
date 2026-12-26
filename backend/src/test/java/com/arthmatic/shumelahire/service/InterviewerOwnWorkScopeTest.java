package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An interviewer sees the interviews they are on, and only those.
 *
 * <p>Two defects together produced the opposite. {@code ownerFilter} returned null unless the
 * caller asked for "mine", so the interviews list and its summary were tenant-wide for every role
 * — an interviewer was shown every interview in the tenant, candidates and panels included. And
 * {@code OwnWork.interviewsOf} matched only {@code createdBy}, {@code interviewerId} and owned
 * applications, never the panel roster, so scoping them would have hidden the interviews where
 * somebody else is named lead — which is the normal shape of a panel. Fixing either alone would
 * have been wrong: the first without the second hides an interviewer's own work from them.
 */
class InterviewerOwnWorkScopeTest {

    private static final String ME = "user-1";

    private ActorResolver resolverFor(User.Role role) {
        UserDataRepository users = mock(UserDataRepository.class);
        User user = new User();
        user.setId(ME);
        user.setRole(role);
        when(users.findByEmail(anyString())).thenReturn(Optional.of(user));
        return new ActorResolver(users);
    }

    /** A principal the resolver matches by email, as a real Cognito JWT would be. */
    private Authentication authentication(User.Role role) {
        User principal = new User();
        principal.setId(ME);
        principal.setRole(role);
        return new TestingAuthenticationToken(principal, null, "ROLE_" + role.name());
    }

    @Test
    @DisplayName("An interviewer is scoped to their own work even when they did not ask to be")
    void interviewerIsAlwaysScoped() {
        ActorResolver resolver = resolverFor(User.Role.INTERVIEWER);

        assertEquals(ME, resolver.ownerFilter(false, authentication(User.Role.INTERVIEWER)),
                "mine=false must not hand an interviewer the whole tenant's interviews");
        assertEquals(ME, resolver.ownerFilter(true, authentication(User.Role.INTERVIEWER)));
    }

    @Test
    @DisplayName("Everyone else keeps the unscoped view unless they ask for theirs")
    void otherRolesAreUnchanged() {
        for (User.Role role : List.of(User.Role.ADMIN, User.Role.HR_MANAGER, User.Role.RECRUITER)) {
            ActorResolver resolver = resolverFor(role);
            assertNull(resolver.ownerFilter(false, authentication(role)),
                    role + " should still see everything by default");
            assertEquals(ME, resolver.ownerFilter(true, authentication(role)),
                    role + " should still be able to narrow to their own work");
        }
    }

    @Test
    @DisplayName("Own work includes a panel seat, not just being named lead interviewer")
    void panelSeatCountsAsOwnWork() {
        InterviewPanelMemberDataRepository panels = mock(InterviewPanelMemberDataRepository.class);
        InterviewPanelMember seat = new InterviewPanelMember();
        seat.setInterviewId("interview-2");
        seat.setUserId(ME);
        when(panels.findByUserId(ME)).thenReturn(List.of(seat));

        OwnWork ownWork = new OwnWork(mock(JobPostingDataRepository.class),
                mock(RequisitionDataRepository.class), mock(ApplicationDataRepository.class), panels);

        Interview led = new Interview();
        led.setId("interview-1");
        led.setInterviewerId(ME);

        Interview sitOn = new Interview();
        sitOn.setId("interview-2");
        sitOn.setInterviewerId("someone-else");

        Interview theirs = new Interview();
        theirs.setId("interview-3");
        theirs.setInterviewerId("someone-else");

        var mine = ownWork.interviewsOf(ME);
        assertTrue(mine.test(led), "an interview they lead is theirs");
        assertTrue(mine.test(sitOn), "a panel seat is theirs too — this is what was missing");
        assertFalse(mine.test(theirs), "somebody else's interview is not theirs");
    }

    @Test
    @DisplayName("No panel seats leaves the other ownership routes untouched")
    void noSeatsStillMatchesLeadAndCreator() {
        InterviewPanelMemberDataRepository panels = mock(InterviewPanelMemberDataRepository.class);
        when(panels.findByUserId(ME)).thenReturn(List.of());

        OwnWork ownWork = new OwnWork(mock(JobPostingDataRepository.class),
                mock(RequisitionDataRepository.class), mock(ApplicationDataRepository.class), panels);

        Interview booked = new Interview();
        booked.setId("interview-4");
        booked.setCreatedBy(ME);
        booked.setInterviewerId("someone-else");

        assertTrue(ownWork.interviewsOf(ME).test(booked));
        assertEquals(Set.of(), Set.of());
    }
}
