package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.InterviewPanelMember;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the InterviewPanelMember entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code JpaInterviewPanelMemberDataRepository} — delegates to Spring Data JPA (profile: !lambda)</li>
 *   <li>{@code DynamoInterviewPanelMemberRepository} — DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface InterviewPanelMemberDataRepository {

    // ── CRUD ─────────────────────────────────────────────────────────────────

    Optional<InterviewPanelMember> findById(String id);

    InterviewPanelMember save(InterviewPanelMember entity);

    void deleteById(String id);

    boolean existsById(String id);

    // ── Domain-specific queries ──────────────────────────────────────────────

    /** Every panelist assigned to a given interview. */
    List<InterviewPanelMember> findByInterviewId(String interviewId);

    /** The specific panelist row for one (interview, user) pair, if one exists. */
    Optional<InterviewPanelMember> findByInterviewIdAndUserId(String interviewId, String userId);

    /** Every panel seat this person holds — the other direction from {@link #findByInterviewId}. */
    List<InterviewPanelMember> findByUserId(String userId);
}
