package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.JobProfileCompetencyRating;
import com.arthmatic.shumelahire.entity.JobProfileKpaEntry;
import com.arthmatic.shumelahire.entity.JobProfileRequirementRow;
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

    @Test
    void requirementRowsRoundTripThroughJson() throws Exception {
        JobProfileRequirementRow row = new JobProfileRequirementRow();
        row.setCategory(JobProfileRequirementRow.RequirementCategory.FORMAL_QUALIFICATION);
        row.setText("Relevant degree in Human Resources or related");
        row.setRating(JobProfileRequirementRow.Rating.ESSENTIAL);
        row.setSortOrder(0);

        List<JobProfileRequirementRow> original = List.of(row);
        String json = mapper.writeValueAsString(original);
        List<JobProfileRequirementRow> roundTripped =
                mapper.readValue(json, new TypeReference<List<JobProfileRequirementRow>>() {});

        assertEquals(1, roundTripped.size());
        assertEquals(JobProfileRequirementRow.RequirementCategory.FORMAL_QUALIFICATION, roundTripped.get(0).getCategory());
        assertEquals("Relevant degree in Human Resources or related", roundTripped.get(0).getText());
        assertEquals(JobProfileRequirementRow.Rating.ESSENTIAL, roundTripped.get(0).getRating());
    }

    @Test
    void competencyRatingsRoundTripThroughJson() throws Exception {
        JobProfileCompetencyRating rating = new JobProfileCompetencyRating();
        rating.setCompetencyName("Deciding and Initiating Action");
        rating.setRating(JobProfileCompetencyRating.Rating.ESSENTIAL);

        List<JobProfileCompetencyRating> original = List.of(rating);
        String json = mapper.writeValueAsString(original);
        List<JobProfileCompetencyRating> roundTripped =
                mapper.readValue(json, new TypeReference<List<JobProfileCompetencyRating>>() {});

        assertEquals(1, roundTripped.size());
        assertEquals("Deciding and Initiating Action", roundTripped.get(0).getCompetencyName());
        assertEquals(JobProfileCompetencyRating.Rating.ESSENTIAL, roundTripped.get(0).getRating());
    }
}
