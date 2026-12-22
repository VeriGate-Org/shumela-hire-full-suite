package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.Application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * findByJobId(jobId) is called only by the four vacancy report generators, each passing the job
 * posting's own id. It used to filter on {@code Application.jobId} — a separate field nothing in
 * the real application-creation flow ever sets ({@code ApplicationService.createApplication} sets
 * {@code jobPostingId}) — so every vacancy report returned zero applications for every real job
 * posting, in every tenant, no matter how much real data existed.
 */
class DynamoApplicationRepositoryFindByJobIdTest {

    private String queriedIndex;
    private String queriedPk;
    private List<Application> stored;
    private DynamoApplicationRepository repository;

    private class FixtureRepository extends DynamoApplicationRepository {
        FixtureRepository(DynamoDbClient client, DynamoDbEnhancedClient enhanced) {
            super(client, enhanced, "test-table");
        }

        @Override
        public List<Application> queryGsiAll(String indexName, String pkValue) {
            queriedIndex = indexName;
            queriedPk = pkValue;
            return stored;
        }
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        stored = List.of();
        DynamoDbEnhancedClient enhanced = Mockito.mock(DynamoDbEnhancedClient.class);
        Mockito.when(enhanced.table(Mockito.anyString(), Mockito.any()))
                .thenReturn(Mockito.mock(DynamoDbTable.class));
        repository = new FixtureRepository(Mockito.mock(DynamoDbClient.class), enhanced);
    }

    private Application application(String id, String jobPostingId) {
        Application app = new Application();
        app.setId(id);
        app.setJobPostingId(jobPostingId);
        return app;
    }

    @Test
    @DisplayName("looks up by the job posting GSI, the same one findByJobPostingIdAndStatus uses")
    void queriesByJobPostingGsi() {
        stored = List.of(application("app-1", "job-1"));

        List<Application> result = repository.findByJobId("job-1");

        assertEquals("GSI2", queriedIndex);
        assertEquals("APP_JOB_POSTING#job-1", queriedPk);
        assertEquals(List.of("app-1"), result.stream().map(Application::getId).toList());
    }

    @Test
    @DisplayName("an application with no jobId attribute set is still found — jobPostingId is what matters")
    void findsApplicationsWithNoJobIdAttributeAtAll() {
        // Real applications never set jobId at all; asserting it stays null here is what pins the
        // fix — matching used to require jobId, which no real row has.
        Application realApplication = application("app-2", "job-2");
        assertTrue(realApplication.getJobId() == null, "jobId must stay unset to reproduce the real bug condition");
        stored = List.of(realApplication);

        List<Application> result = repository.findByJobId("job-2");

        assertEquals(1, result.size());
        assertEquals("app-2", result.get(0).getId());
    }
}
