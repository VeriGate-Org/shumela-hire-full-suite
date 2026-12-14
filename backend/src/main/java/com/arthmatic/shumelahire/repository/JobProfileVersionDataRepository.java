package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.JobProfileVersion;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the JobProfileVersion entity — the append-only
 * content history for one JobProfile. No hard delete: lifecycle is handled at the JobProfile
 * level via status (archive/reactivate), not by removing version rows.
 */
public interface JobProfileVersionDataRepository {

    Optional<JobProfileVersion> findById(String id);

    JobProfileVersion save(JobProfileVersion entity);

    /** Every version of one profile, newest-first. */
    List<JobProfileVersion> findVersionHistory(String jobProfileId);

    /** A specific past version of one profile, if it exists. */
    Optional<JobProfileVersion> findByJobProfileIdAndVersionNumber(String jobProfileId, Integer versionNumber);
}
