package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.ReferenceCheck;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the ReferenceCheck entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code DynamoReferenceCheckRepository} -- DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface ReferenceCheckDataRepository {

    Optional<ReferenceCheck> findById(String id);

    ReferenceCheck save(ReferenceCheck entity);

    void deleteById(String id);

    boolean existsById(String id);

    /** Every reference check for the current tenant. */
    List<ReferenceCheck> findAll();

    /** Reference checks for a given application, newest first. */
    List<ReferenceCheck> findByApplicationIdOrderByCreatedAtDesc(String applicationId);

    /** The one reference check carrying this access token, if any — rejects nothing itself;
     *  the caller (service layer) decides what an already-consumed or expired token means. */
    Optional<ReferenceCheck> findByAccessToken(String accessToken);

    /** Self-service requests sitting in SENT past the reminder window, tenant-wide — the staff
     *  "needs follow-up" list. */
    List<ReferenceCheck> findSentBefore(java.time.LocalDateTime cutoff);
}
