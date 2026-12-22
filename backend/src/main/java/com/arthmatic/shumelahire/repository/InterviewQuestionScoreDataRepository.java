package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.InterviewQuestionScore;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the InterviewQuestionScore entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code JpaInterviewQuestionScoreDataRepository} — delegates to Spring Data JPA (profile: !lambda)</li>
 *   <li>{@code DynamoInterviewQuestionScoreRepository} — DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface InterviewQuestionScoreDataRepository {

    // ── CRUD ─────────────────────────────────────────────────────────────────

    Optional<InterviewQuestionScore> findById(String id);

    InterviewQuestionScore save(InterviewQuestionScore entity);

    void deleteById(String id);

    // ── Domain-specific queries ──────────────────────────────────────────────

    /** Every score recorded against an interview, across every panelist and question. */
    List<InterviewQuestionScore> findByInterviewId(String interviewId);

    /** One panelist's scores for an interview — the set this panelist has submitted so far. */
    List<InterviewQuestionScore> findByInterviewIdAndPanelistUserId(String interviewId, String panelistUserId);

    /** The specific (interview, question, panelist) row, if that panelist already scored it —
     *  resubmitting updates this row rather than creating a duplicate. */
    Optional<InterviewQuestionScore> findByInterviewIdAndQuestionIdAndPanelistUserId(
            String interviewId, String questionId, String panelistUserId);
}
