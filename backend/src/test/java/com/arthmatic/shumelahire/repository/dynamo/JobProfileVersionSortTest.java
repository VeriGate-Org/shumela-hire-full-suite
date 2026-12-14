package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.JobProfileVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The in-memory "latest version" ordering behind {@code DynamoJobProfileVersionRepository} — the
 * direct analog of {@code RequisitionSortTest}. Pinned against the static, package-private
 * helper so it can be tested without a live DynamoDB client, and because nothing here relies on
 * native numeric sort-key ordering (no zero-padding), this is the only place the ordering is
 * actually enforced.
 */
class JobProfileVersionSortTest {

    private static JobProfileVersion version(int number) {
        JobProfileVersion v = new JobProfileVersion();
        v.setVersionNumber(number);
        return v;
    }

    private static List<Integer> numbers(List<JobProfileVersion> versions) {
        return versions.stream().map(JobProfileVersion::getVersionNumber).toList();
    }

    @Test
    @DisplayName("versions fetched out of order sort newest-first")
    void sortsNewestFirstRegardlessOfFetchOrder() {
        List<JobProfileVersion> fetched = List.of(version(1), version(3), version(2));

        List<JobProfileVersion> sorted = DynamoJobProfileVersionRepository.sortedByVersionDesc(fetched);

        assertEquals(List.of(3, 2, 1), numbers(sorted));
    }

    @Test
    @DisplayName("a single version sorts trivially")
    void singleVersion() {
        List<JobProfileVersion> sorted = DynamoJobProfileVersionRepository.sortedByVersionDesc(List.of(version(1)));

        assertEquals(List.of(1), numbers(sorted));
    }
}
