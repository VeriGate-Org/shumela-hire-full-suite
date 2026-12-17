package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.AgencySourcingRequest;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the AgencySourcingRequest entity (register #43).
 */
public interface AgencySourcingRequestDataRepository {

    Optional<AgencySourcingRequest> findById(String id);

    AgencySourcingRequest save(AgencySourcingRequest entity);

    void deleteById(String id);

    boolean existsById(String id);

    /** Requests made for a specific job posting, so the posting page can show what's been asked for. */
    List<AgencySourcingRequest> findByJobPostingId(String jobPostingId);

    /** All sourcing requests for the current tenant. */
    List<AgencySourcingRequest> findAll();
}
