package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.InterviewQuestionSet;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the InterviewQuestionSet entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code JpaInterviewQuestionSetDataRepository} — delegates to Spring Data JPA (profile: !lambda)</li>
 *   <li>{@code DynamoInterviewQuestionSetRepository} — DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface InterviewQuestionSetDataRepository {

    // ── CRUD ─────────────────────────────────────────────────────────────────

    Optional<InterviewQuestionSet> findById(String id);

    InterviewQuestionSet save(InterviewQuestionSet entity);

    void deleteById(String id);

    boolean existsById(String id);

    List<InterviewQuestionSet> findAll();

    // ── Domain-specific queries ──────────────────────────────────────────────

    /** Question sets built for a specific requisition. */
    List<InterviewQuestionSet> findByRequisitionId(String requisitionId);

    /** Reusable sets not tied to any one requisition. */
    List<InterviewQuestionSet> findActiveGeneric();
}
