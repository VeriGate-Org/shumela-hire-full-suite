package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.DelinquentRegisterCheckRecord;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the DelinquentRegisterCheckRecord entity — register
 * #84.
 */
public interface DelinquentRegisterCheckRecordDataRepository {

    Optional<DelinquentRegisterCheckRecord> findById(String id);

    DelinquentRegisterCheckRecord save(DelinquentRegisterCheckRecord entity);

    /** Every check run for a given application, newest first. */
    List<DelinquentRegisterCheckRecord> findByApplicationIdOrderByCheckedAtDesc(String applicationId);

    /** The most recent check run for an application, if one has ever been run — what the
     *  pipeline gate actually reads. */
    default Optional<DelinquentRegisterCheckRecord> findLatestByApplicationId(String applicationId) {
        return findByApplicationIdOrderByCheckedAtDesc(applicationId).stream().findFirst();
    }
}
