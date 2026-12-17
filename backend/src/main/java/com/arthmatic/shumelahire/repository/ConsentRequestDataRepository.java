package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the ConsentRequest entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code DynamoConsentRequestRepository} -- DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface ConsentRequestDataRepository {

    Optional<ConsentRequest> findById(String id);

    ConsentRequest save(ConsentRequest entity);

    void deleteById(String id);

    boolean existsById(String id);

    /** Every consent request for the current tenant — used by {@code ESignatureEventApplier}'s
     *  envelope-id lookup, the same pattern {@code OfferDataRepository}/
     *  {@code EmployeeDocumentDataRepository} already expose it for. */
    List<ConsentRequest> findAll();

    /** Consent requests for a given application, newest first. */
    List<ConsentRequest> findByApplicationIdOrderByCreatedAtDesc(String applicationId);

    /** Manually-flagged requests still sitting in the given status, tenant-wide — the staff
     *  "awaiting manual completion" follow-up list. */
    List<ConsentRequest> findByHandledManuallyTrueAndStatus(ConsentRequestStatus status);
}
