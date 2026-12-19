package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.repository.dynamo.items.ApplicantItem;
import com.arthmatic.shumelahire.service.DataEncryptionService;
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
 * save() on a brand-new applicant must hand back the id it was stored under. It did not: the id
 * was generated in toItem() and never copied back, so the public application form stored the CV
 * under cvs/null and failed with "Applicant not found: null".
 */
class DynamoApplicantRepositorySaveTest {

    private DynamoDbTable<ApplicantItem> table;
    private DynamoApplicantRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        table = mock(DynamoDbTable.class);
        DynamoDbEnhancedClient enhanced = mock(DynamoDbEnhancedClient.class);
        when(enhanced.table(anyString(), any(TableSchema.class))).thenReturn((DynamoDbTable) table);
        DataEncryptionService encryption = mock(DataEncryptionService.class);
        when(encryption.encryptPII(any())).thenAnswer(inv -> inv.getArgument(0));
        repository = new DynamoApplicantRepository(mock(DynamoDbClient.class), enhanced, "table", encryption);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void aNewApplicantComesBackWithTheIdItWasStoredUnder() {
        Applicant applicant = new Applicant();
        applicant.setEmail("thandi@example.com");
        applicant.setName("Thandi");

        Applicant saved = repository.save(applicant);

        ArgumentCaptor<ApplicantItem> written = ArgumentCaptor.forClass(ApplicantItem.class);
        verify(table).putItem(written.capture());
        assertThat(saved.getId()).isNotBlank().isEqualTo(written.getValue().getId());
    }

    @Test
    void anExistingApplicantKeepsItsId() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-7");
        applicant.setEmail("thandi@example.com");

        assertThat(repository.save(applicant).getId()).isEqualTo("applicant-7");
    }
}
