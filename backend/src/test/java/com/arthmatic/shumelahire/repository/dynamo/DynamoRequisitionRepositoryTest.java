package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.CompetencyCategory;
import com.arthmatic.shumelahire.entity.RequisitionCompetency;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #45 — the same serialize/deserialize round-trip
 * {@code DynamoRequisitionRepository.toItem}/{@code toEntity} run against {@code competenciesJson},
 * exercised directly rather than against a live table (no DynamoDB integration harness exists in
 * this repo — see {@code DynamoJobProfileVersionRepositoryTest}'s own note on this).
 */
class DynamoRequisitionRepositoryTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void competenciesRoundTripThroughJson() throws Exception {
        List<RequisitionCompetency> original = List.of(
                new RequisitionCompetency(CompetencyCategory.BEHAVIOURAL, "Teamwork", true),
                new RequisitionCompetency(CompetencyCategory.LEADERSHIP, "Strategic thinking", false));

        String json = mapper.writeValueAsString(original);
        List<RequisitionCompetency> roundTripped =
                mapper.readValue(json, new TypeReference<List<RequisitionCompetency>>() {});

        assertEquals(2, roundTripped.size());
        assertEquals(CompetencyCategory.BEHAVIOURAL, roundTripped.get(0).getCategory());
        assertEquals("Teamwork", roundTripped.get(0).getCompetencyName());
        assertTrue(roundTripped.get(0).getRequired());
        assertEquals(CompetencyCategory.LEADERSHIP, roundTripped.get(1).getCategory());
        assertEquals("Strategic thinking", roundTripped.get(1).getCompetencyName());
    }
}
