package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.PsychometricAssessmentConsent;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the PsychometricAssessmentConsent entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code DynamoPsychometricAssessmentConsentRepository} -- DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface PsychometricAssessmentConsentDataRepository {

    Optional<PsychometricAssessmentConsent> findById(String id);

    PsychometricAssessmentConsent save(PsychometricAssessmentConsent entity);

    void deleteById(String id);

    boolean existsById(String id);

    /** Consent records for a given application, newest first. */
    List<PsychometricAssessmentConsent> findByApplicationIdOrderByCreatedAtDesc(String applicationId);
}
