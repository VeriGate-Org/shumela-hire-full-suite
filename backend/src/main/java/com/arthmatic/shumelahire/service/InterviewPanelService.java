package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.InterviewPanelRole;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Register #90: a real, structured interview panel roster, replacing
 * {@code Interview.additionalInterviewers} (a free-text, comma-separated name string with no
 * captured email — see {@code InterviewScheduler.tsx} and reg-87's own research for why that field
 * is effectively dead for anything beyond display).
 */
@Service
public class InterviewPanelService {

    @Autowired
    private InterviewPanelMemberDataRepository panelMemberRepository;

    @Autowired
    private UserDataRepository userRepository;

    /** The panelist's resolved account, so a caller that needs their email/name doesn't have to
     *  look it up separately — the primary reason this roster exists at all (see register #87's
     *  Open Questions on a future pre-fill enhancement). */
    public record PanelMemberWithUser(InterviewPanelMember member, User user) {}

    public InterviewPanelMember assignPanelMember(String interviewId, String userId, InterviewPanelRole role) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));

        Optional<InterviewPanelMember> existing =
                panelMemberRepository.findByInterviewIdAndUserId(interviewId, userId);
        if (existing.isPresent()) {
            InterviewPanelMember member = existing.get();
            member.setRole(role);
            return panelMemberRepository.save(member);
        }

        InterviewPanelMember member = new InterviewPanelMember();
        member.setInterviewId(interviewId);
        member.setUserId(user.getId());
        member.setRole(role == null ? InterviewPanelRole.MEMBER : role);
        member.setInvitedAt(LocalDateTime.now());
        member.setCreatedAt(LocalDateTime.now());
        return panelMemberRepository.save(member);
    }

    public void removePanelMember(String interviewId, String userId) {
        InterviewPanelMember member = panelMemberRepository.findByInterviewIdAndUserId(interviewId, userId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No panel member " + userId + " on interview " + interviewId));
        panelMemberRepository.deleteById(member.getId());
    }

    public List<InterviewPanelMember> getPanelForInterview(String interviewId) {
        return panelMemberRepository.findByInterviewId(interviewId);
    }

    /** The roster, each row paired with the real account it refers to — the email/name resolution
     *  this plan's panel identity work exists to make possible. */
    public List<PanelMemberWithUser> getPanelWithUsers(String interviewId) {
        return getPanelForInterview(interviewId).stream()
                .map(member -> new PanelMemberWithUser(member,
                        userRepository.findById(member.getUserId()).orElse(null)))
                .toList();
    }
}
