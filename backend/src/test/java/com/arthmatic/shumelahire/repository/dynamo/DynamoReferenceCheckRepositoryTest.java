package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.entity.ReferenceCheckCompletionMethod;
import com.arthmatic.shumelahire.entity.ReferenceCheckResponse;
import com.arthmatic.shumelahire.entity.ReferenceCheckStatus;
import com.arthmatic.shumelahire.repository.dynamo.items.ReferenceCheckItem;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * toEntity()/toItem() round-trip for the ReferenceCheck entity — register #82. Pins the one
 * deliberate asymmetry: a record with no access token (hypothetically) gets no GSI3 entry at all,
 * rather than every token-less record colliding on the same empty-string GSI key.
 */
class DynamoReferenceCheckRepositoryTest {

    private DynamoDbTable<ReferenceCheckItem> table;
    private DynamoReferenceCheckRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        table = mock(DynamoDbTable.class);
        DynamoDbEnhancedClient enhanced = mock(DynamoDbEnhancedClient.class);
        when(enhanced.table(anyString(), any(TableSchema.class))).thenReturn((DynamoDbTable) table);
        repository = new DynamoReferenceCheckRepository(mock(DynamoDbClient.class), enhanced, "table");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private ReferenceCheck fullReferenceCheck() {
        ReferenceCheck rc = new ReferenceCheck();
        Application application = new Application();
        application.setId("app-42");
        rc.setApplication(application);
        rc.setRefereeName("Jane Referee");
        rc.setRefereeEmail("jane@example.com");
        rc.setRefereePhone("+27000000000");
        rc.setRelationshipToApplicant("Former manager");
        rc.setStatus(ReferenceCheckStatus.COMPLETED);
        rc.setCompletionMethod(ReferenceCheckCompletionMethod.PHONE);
        rc.setCompletedByUserId("staff-1");
        rc.setAccessToken("tok-abc123");
        rc.setTokenExpiresAt(LocalDateTime.of(2027, 1, 1, 0, 0));
        rc.setRequestedBy("user-1");
        rc.setRequestedAt(LocalDateTime.of(2026, 12, 20, 9, 0));
        rc.setSentAt(LocalDateTime.of(2026, 12, 20, 9, 5));
        rc.setCompletedAt(LocalDateTime.of(2026, 12, 21, 10, 0));
        rc.setCreatedAt(LocalDateTime.of(2026, 12, 20, 8, 59));
        rc.setResponses(List.of(new ReferenceCheckResponse("q1", "How long have you known them?", "Three years")));
        return rc;
    }

    @Test
    @DisplayName("Every field survives a save → reload round trip")
    void roundTrip_preservesAllFields() {
        ReferenceCheck saved = repository.save(fullReferenceCheck());

        ArgumentCaptor<ReferenceCheckItem> written = ArgumentCaptor.forClass(ReferenceCheckItem.class);
        verify(table).putItem(written.capture());
        ReferenceCheckItem item = written.getValue();

        when(table.getItem(any(software.amazon.awssdk.enhanced.dynamodb.Key.class))).thenReturn(item);
        ReferenceCheck reloaded = repository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.getApplication().getId()).isEqualTo("app-42");
        assertThat(reloaded.getRefereeName()).isEqualTo("Jane Referee");
        assertThat(reloaded.getRefereeEmail()).isEqualTo("jane@example.com");
        assertThat(reloaded.getRefereePhone()).isEqualTo("+27000000000");
        assertThat(reloaded.getRelationshipToApplicant()).isEqualTo("Former manager");
        assertThat(reloaded.getStatus()).isEqualTo(ReferenceCheckStatus.COMPLETED);
        assertThat(reloaded.getCompletionMethod()).isEqualTo(ReferenceCheckCompletionMethod.PHONE);
        assertThat(reloaded.getCompletedByUserId()).isEqualTo("staff-1");
        assertThat(reloaded.getAccessToken()).isEqualTo("tok-abc123");
        assertThat(reloaded.getTokenExpiresAt()).isEqualTo(LocalDateTime.of(2027, 1, 1, 0, 0));
        assertThat(reloaded.getResponses()).hasSize(1);
        assertThat(reloaded.getResponses().get(0).getAnswerText()).isEqualTo("Three years");
    }

    @Test
    @DisplayName("A new record is handed back with the id it was actually stored under")
    void save_newRecord_returnsGeneratedId() {
        ReferenceCheck saved = repository.save(fullReferenceCheck());

        ArgumentCaptor<ReferenceCheckItem> written = ArgumentCaptor.forClass(ReferenceCheckItem.class);
        verify(table).putItem(written.capture());

        assertThat(saved.getId()).isNotBlank().isEqualTo(written.getValue().getId());
    }

    @Test
    @DisplayName("GSI3 (token lookup) is set when an access token exists")
    void toItem_setsTokenGsiWhenTokenPresent() {
        repository.save(fullReferenceCheck());

        ArgumentCaptor<ReferenceCheckItem> written = ArgumentCaptor.forClass(ReferenceCheckItem.class);
        verify(table).putItem(written.capture());

        assertThat(written.getValue().getGsi3pk()).isEqualTo("REFCHECK_TOKEN#tok-abc123");
    }

    @Test
    @DisplayName("GSI3 is omitted (not a shared empty-string key) when there is no access token")
    void toItem_omitsTokenGsiWhenTokenAbsent() {
        ReferenceCheck rc = fullReferenceCheck();
        rc.setAccessToken(null);

        repository.save(rc);

        ArgumentCaptor<ReferenceCheckItem> written = ArgumentCaptor.forClass(ReferenceCheckItem.class);
        verify(table).putItem(written.capture());

        assertThat(written.getValue().getGsi3pk()).isNull();
    }
}
