package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.repository.dynamo.items.InterviewItem;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
 * toItem() generates a fresh id for a brand-new interview and writes it onto the DynamoDB item,
 * but never back onto the entity passed in — every createInterview caller got a null id back,
 * breaking anything that reads save()'s return value (the panel-roster reconciliation in
 * InterviewController.createInterview, the id this API hands back to the frontend). Fixed via
 * afterSave(), the same extension point DynamoReferenceCheckRepository already uses.
 */
class DynamoInterviewRepositoryTest {

    private DynamoDbTable<InterviewItem> table;
    private DynamoInterviewRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        table = mock(DynamoDbTable.class);
        DynamoDbEnhancedClient enhanced = mock(DynamoDbEnhancedClient.class);
        when(enhanced.table(anyString(), any(TableSchema.class))).thenReturn((DynamoDbTable) table);
        repository = new DynamoInterviewRepository(mock(DynamoDbClient.class), enhanced, "table");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private Interview newInterview() {
        Interview interview = new Interview();
        Application application = new Application();
        application.setId("app-1");
        interview.setApplication(application);
        return interview;
    }

    @Test
    @DisplayName("A brand-new interview is handed back with the id it was actually stored under")
    void save_newRecord_returnsGeneratedId() {
        Interview saved = repository.save(newInterview());

        ArgumentCaptor<InterviewItem> written = ArgumentCaptor.forClass(InterviewItem.class);
        verify(table).putItem(written.capture());

        assertThat(saved.getId()).isNotBlank().isEqualTo(written.getValue().getId());
    }

    @Test
    @DisplayName("An interview that already has an id keeps it, rather than being overwritten")
    void save_existingRecord_keepsItsOwnId() {
        Interview interview = newInterview();
        interview.setId("interview-42");

        Interview saved = repository.save(interview);

        assertThat(saved.getId()).isEqualTo("interview-42");
    }
}
