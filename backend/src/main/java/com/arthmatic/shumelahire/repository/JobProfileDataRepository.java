package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.JobProfile;
import com.arthmatic.shumelahire.entity.JobProfileStatus;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the JobProfile entity (library header rows).
 */
public interface JobProfileDataRepository {

    Optional<JobProfile> findById(String id);

    JobProfile save(JobProfile entity);

    boolean existsById(String id);

    List<JobProfile> findAll();

    /** Library entries with the given status, newest-edited first. */
    List<JobProfile> findAllByStatus(JobProfileStatus status);

    /** Convenience for the create-requisition picker — defaults to ACTIVE entries only. */
    List<JobProfile> findAllActive();

    /** Entries owned by a given HCBP (HR_MANAGER/ADMIN) user. */
    List<JobProfile> findByOwner(String ownerUserId);
}
