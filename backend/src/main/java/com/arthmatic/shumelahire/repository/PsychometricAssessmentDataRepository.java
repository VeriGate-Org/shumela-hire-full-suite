package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.PsychometricAssessment;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the PsychometricAssessment entity (register #57
 * follow-up).
 */
public interface PsychometricAssessmentDataRepository {

    Optional<PsychometricAssessment> findById(String id);

    PsychometricAssessment save(PsychometricAssessment entity);

    void deleteById(String id);

    boolean existsById(String id);

    /** Assessments for a given application, newest first — same pattern as ConsentRequest's own. */
    List<PsychometricAssessment> findByApplicationIdOrderByCreatedAtDesc(String applicationId);
}
