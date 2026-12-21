package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.DelinquentRegisterCheckRecord;
import com.arthmatic.shumelahire.repository.dynamo.items.DelinquentRegisterCheckRecordItem;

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
 * toEntity()/toItem() round-trip for the DelinquentRegisterCheckRecord entity — register #84.
 * Same append-only, GSI2-by-application-newest-first shape as {@code DynamoReferenceCheckRepository}.
 */
class DynamoDelinquentRegisterCheckRecordRepositoryTest {

    private DynamoDbTable<DelinquentRegisterCheckRecordItem> table;
    private DynamoDelinquentRegisterCheckRecordRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        table = mock(DynamoDbTable.class);
        DynamoDbEnhancedClient enhanced = mock(DynamoDbEnhancedClient.class);
        when(enhanced.table(anyString(), any(TableSchema.class))).thenReturn((DynamoDbTable) table);
        repository = new DynamoDelinquentRegisterCheckRecordRepository(mock(DynamoDbClient.class), enhanced, "table");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private DelinquentRegisterCheckRecord matchedRecord() {
        DelinquentRegisterCheckRecord record = new DelinquentRegisterCheckRecord();
        Application application = new Application();
        application.setId("app-42");
        record.setApplication(application);
        record.setMatched(true);
        record.setMatchedName("Jane Doe");
        record.setMatchedCategory("Fraud");
        record.setMatchedReason("Invoiced twice for the same work");
        record.setCheckedByUserId("user-1");
        record.setCheckedAt(LocalDateTime.of(2026, 12, 21, 10, 0));
        return record;
    }

    @Test
    @DisplayName("Every field survives a save -> reload round trip")
    void roundTrip_preservesAllFields() {
        DelinquentRegisterCheckRecord saved = repository.save(matchedRecord());

        ArgumentCaptor<DelinquentRegisterCheckRecordItem> written =
                ArgumentCaptor.forClass(DelinquentRegisterCheckRecordItem.class);
        verify(table).putItem(written.capture());
        DelinquentRegisterCheckRecordItem item = written.getValue();

        when(table.getItem(any(software.amazon.awssdk.enhanced.dynamodb.Key.class))).thenReturn(item);
        DelinquentRegisterCheckRecord reloaded = repository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.getApplication().getId()).isEqualTo("app-42");
        assertThat(reloaded.isMatched()).isTrue();
        assertThat(reloaded.getMatchedName()).isEqualTo("Jane Doe");
        assertThat(reloaded.getMatchedCategory()).isEqualTo("Fraud");
        assertThat(reloaded.getMatchedReason()).isEqualTo("Invoiced twice for the same work");
        assertThat(reloaded.getCheckedByUserId()).isEqualTo("user-1");
        assertThat(reloaded.getCheckedAt()).isEqualTo(LocalDateTime.of(2026, 12, 21, 10, 0));
    }

    @Test
    @DisplayName("A new record is handed back with the id it was actually stored under")
    void save_newRecord_returnsGeneratedId() {
        DelinquentRegisterCheckRecord saved = repository.save(matchedRecord());

        ArgumentCaptor<DelinquentRegisterCheckRecordItem> written =
                ArgumentCaptor.forClass(DelinquentRegisterCheckRecordItem.class);
        verify(table).putItem(written.capture());

        assertThat(saved.getId()).isNotBlank().isEqualTo(written.getValue().getId());
    }

    @Test
    @DisplayName("GSI2 is keyed by application id, so findByApplicationIdOrderByCheckedAtDesc can page through it")
    void toItem_setsApplicationGsi() {
        repository.save(matchedRecord());

        ArgumentCaptor<DelinquentRegisterCheckRecordItem> written =
                ArgumentCaptor.forClass(DelinquentRegisterCheckRecordItem.class);
        verify(table).putItem(written.capture());

        assertThat(written.getValue().getGsi2pk()).isEqualTo("DELINQUENTCHECK_APP#app-42");
    }

    @Test
    @DisplayName("A clear (non-matched) result round-trips its matched flag as false, not just absent")
    void roundTrip_preservesClearResult() {
        DelinquentRegisterCheckRecord clear = matchedRecord();
        clear.setMatched(false);
        clear.setMatchedName(null);
        clear.setMatchedCategory(null);
        clear.setMatchedReason(null);

        DelinquentRegisterCheckRecord saved = repository.save(clear);

        ArgumentCaptor<DelinquentRegisterCheckRecordItem> written =
                ArgumentCaptor.forClass(DelinquentRegisterCheckRecordItem.class);
        verify(table).putItem(written.capture());
        DelinquentRegisterCheckRecordItem item = written.getValue();

        when(table.getItem(any(software.amazon.awssdk.enhanced.dynamodb.Key.class))).thenReturn(item);
        DelinquentRegisterCheckRecord reloaded = repository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.isMatched()).isFalse();
        assertThat(reloaded.getMatchedName()).isNull();
    }

    @Test
    @DisplayName("findByApplicationIdOrderByCheckedAtDesc queries GSI2 and sorts newest first")
    void findByApplicationId_sortsNewestFirst() {
        DynamoDelinquentRegisterCheckRecordRepository spy = new DynamoDelinquentRegisterCheckRecordRepository(
                mock(DynamoDbClient.class), mock(DynamoDbEnhancedClient.class), "table") {
            @Override
            public List<DelinquentRegisterCheckRecord> queryGsiAll(String gsiName, String pk) {
                DelinquentRegisterCheckRecord older = new DelinquentRegisterCheckRecord();
                older.setCheckedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
                DelinquentRegisterCheckRecord newer = new DelinquentRegisterCheckRecord();
                newer.setCheckedAt(LocalDateTime.of(2026, 12, 1, 0, 0));
                return List.of(older, newer);
            }
        };

        List<DelinquentRegisterCheckRecord> results = spy.findByApplicationIdOrderByCheckedAtDesc("app-42");

        assertThat(results).hasSize(2);
        assertThat(results.get(0).getCheckedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 0, 0));
        assertThat(results.get(1).getCheckedAt()).isEqualTo(LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
