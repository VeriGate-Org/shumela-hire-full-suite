package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.JobProfileKpaEntry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * No live DynamoDB integration harness exists in this repo (confirmed — the only Testcontainers
 * reference, RlsIsolationTest, is @Disabled and targets Postgres RLS, not DynamoDB), so this
 * exercises the same serialize/deserialize round-trip DynamoJobProfileVersionRepository.toItem/
 * toEntity run against the keyPerformanceAreasJson column, without needing a live table.
 */
class DynamoJobProfileVersionRepositoryTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void kpaEntriesRoundTripThroughJson() throws Exception {
        JobProfileKpaEntry withSubheading = new JobProfileKpaEntry();
        withSubheading.setCategory("FUNCTIONAL OPERATIONS MANAGEMENT");
        withSubheading.setSubheading("HC Execution");
        withSubheading.setObjectives(List.of(
                "Partners with the Senior HCBP/HCBP to drive the implementation of strategies.",
                "Communicate and engage with respective Divisions' management and/or employees"));
        withSubheading.setSortOrder(0);

        JobProfileKpaEntry withoutSubheading = new JobProfileKpaEntry();
        withoutSubheading.setCategory("LEARNING AND GROWTH");
        withoutSubheading.setSubheading(null);
        withoutSubheading.setObjectives(List.of("To continuously research and find new ways of doing the work."));
        withoutSubheading.setSortOrder(1);

        List<JobProfileKpaEntry> original = List.of(withSubheading, withoutSubheading);

        String json = mapper.writeValueAsString(original);
        List<JobProfileKpaEntry> roundTripped = mapper.readValue(json, new TypeReference<List<JobProfileKpaEntry>>() {});

        assertEquals(2, roundTripped.size());
        assertEquals("FUNCTIONAL OPERATIONS MANAGEMENT", roundTripped.get(0).getCategory());
        assertEquals("HC Execution", roundTripped.get(0).getSubheading());
        assertEquals(2, roundTripped.get(0).getObjectives().size());
        assertEquals("LEARNING AND GROWTH", roundTripped.get(1).getCategory());
        assertNull(roundTripped.get(1).getSubheading());
        assertEquals(1, roundTripped.get(1).getObjectives().size());
    }
}
