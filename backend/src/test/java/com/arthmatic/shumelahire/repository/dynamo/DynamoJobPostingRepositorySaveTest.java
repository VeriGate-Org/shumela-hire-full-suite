package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.dynamo.items.JobPostingItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * save() on a brand-new job posting must hand back the id it was stored under. It did not, so
 * publishing from a requisition, which saves the posting and then publishes it by id, failed with
 * "Job posting not found: null".
 */
class DynamoJobPostingRepositorySaveTest {

    private DynamoDbTable<JobPostingItem> table;
    private DynamoJobPostingRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        table = mock(DynamoDbTable.class);
        DynamoDbEnhancedClient enhanced = mock(DynamoDbEnhancedClient.class);
        when(enhanced.table(anyString(), any(TableSchema.class))).thenReturn((DynamoDbTable) table);
        repository = new DynamoJobPostingRepository(mock(DynamoDbClient.class), enhanced, "table");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void aNewPostingComesBackWithTheIdItWasStoredUnder() {
        JobPosting posting = new JobPosting();
        posting.setTitle("Senior Investment Analyst");
        posting.setSlug("senior-investment-analyst");

        JobPosting saved = repository.save(posting);

        ArgumentCaptor<JobPostingItem> written = ArgumentCaptor.forClass(JobPostingItem.class);
        verify(table).putItem(written.capture());
        assertThat(saved.getId()).isNotBlank().isEqualTo(written.getValue().getId());
    }

    @Test
    void anExistingPostingKeepsItsId() {
        JobPosting posting = new JobPosting();
        posting.setId("posting-7");
        posting.setTitle("Analyst");
        posting.setSlug("analyst");

        assertThat(repository.save(posting).getId()).isEqualTo("posting-7");
    }
}
