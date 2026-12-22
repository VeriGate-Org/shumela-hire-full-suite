package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.InterviewPanelRole;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #90: the structured panel roster replacing {@code additionalInterviewers}'s free-text
 * name string. Real, resolvable {@code userId}s only — a user that doesn't exist is refused before
 * anything is persisted.
 */
@ExtendWith(MockitoExtension.class)
class InterviewPanelServiceTest {

    @Mock private InterviewPanelMemberDataRepository panelMemberRepository;
    @Mock private UserDataRepository userRepository;

    @InjectMocks
    private InterviewPanelService service;

    private User panelist;

    @BeforeEach
    void setUp() {
        panelist = new User();
        panelist.setId("user-1");
        panelist.setFirstName("Thandi");
        panelist.setLastName("Molefe");
        panelist.setEmail("thandi@example.com");
    }

    @Test
    @DisplayName("assigns a new panel member with a resolvable userId")
    void assignsNewPanelMember() {
        when(userRepository.findById("user-1")).thenReturn(Optional.of(panelist));
        when(panelMemberRepository.findByInterviewIdAndUserId("interview-1", "user-1"))
                .thenReturn(Optional.empty());
        when(panelMemberRepository.save(any(InterviewPanelMember.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        InterviewPanelMember saved = service.assignPanelMember("interview-1", "user-1", InterviewPanelRole.CHAIR);

        assertThat(saved.getInterviewId()).isEqualTo("interview-1");
        assertThat(saved.getUserId()).isEqualTo("user-1");
        assertThat(saved.getRole()).isEqualTo(InterviewPanelRole.CHAIR);
        assertThat(saved.getInvitedAt()).isNotNull();
    }

    @Test
    @DisplayName("assigning an unresolvable userId is refused before anything is persisted")
    void refusesUnknownUser() {
        when(userRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> service.assignPanelMember("interview-1", "ghost", InterviewPanelRole.MEMBER));

        verify(panelMemberRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("re-assigning an existing panelist updates their role rather than duplicating the row")
    void reassigningUpdatesRoleNotDuplicate() {
        InterviewPanelMember existing = new InterviewPanelMember();
        existing.setId("member-1");
        existing.setInterviewId("interview-1");
        existing.setUserId("user-1");
        existing.setRole(InterviewPanelRole.MEMBER);

        when(userRepository.findById("user-1")).thenReturn(Optional.of(panelist));
        when(panelMemberRepository.findByInterviewIdAndUserId("interview-1", "user-1"))
                .thenReturn(Optional.of(existing));
        when(panelMemberRepository.save(any(InterviewPanelMember.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        InterviewPanelMember updated = service.assignPanelMember("interview-1", "user-1", InterviewPanelRole.CHAIR);

        assertThat(updated.getId()).isEqualTo("member-1");
        assertThat(updated.getRole()).isEqualTo(InterviewPanelRole.CHAIR);

        ArgumentCaptor<InterviewPanelMember> captor = ArgumentCaptor.forClass(InterviewPanelMember.class);
        verify(panelMemberRepository).save(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo("member-1");
    }

    @Test
    @DisplayName("removing a panelist deletes their specific row")
    void removesPanelMember() {
        InterviewPanelMember existing = new InterviewPanelMember();
        existing.setId("member-1");
        when(panelMemberRepository.findByInterviewIdAndUserId("interview-1", "user-1"))
                .thenReturn(Optional.of(existing));

        service.removePanelMember("interview-1", "user-1");

        verify(panelMemberRepository).deleteById("member-1");
    }

    @Test
    @DisplayName("removing a panelist who was never assigned is refused")
    void removingUnassignedPanelistRefused() {
        when(panelMemberRepository.findByInterviewIdAndUserId("interview-1", "user-1"))
                .thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> service.removePanelMember("interview-1", "user-1"));
    }

    @Test
    @DisplayName("getPanelWithUsers pairs each roster row with its resolved account")
    void pairsRosterWithResolvedUsers() {
        InterviewPanelMember member = new InterviewPanelMember();
        member.setInterviewId("interview-1");
        member.setUserId("user-1");
        member.setRole(InterviewPanelRole.CHAIR);
        when(panelMemberRepository.findByInterviewId("interview-1")).thenReturn(List.of(member));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(panelist));

        List<InterviewPanelService.PanelMemberWithUser> result = service.getPanelWithUsers("interview-1");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).member()).isEqualTo(member);
        assertThat(result.get(0).user().getEmail()).isEqualTo("thandi@example.com");
    }
}
