package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.RescheduleRequest;
import com.arthmatic.shumelahire.entity.RescheduleRequestStatus;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the RescheduleRequest entity — register #118.
 */
public interface RescheduleRequestDataRepository {

    Optional<RescheduleRequest> findById(String id);

    RescheduleRequest save(RescheduleRequest entity);

    /** Every request raised against one interview, newest last. */
    List<RescheduleRequest> findByInterviewId(String interviewId);

    /** The coordinator queue: a status query, not a scan over every request ever raised. */
    List<RescheduleRequest> findByStatus(RescheduleRequestStatus status);
}
