package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.dynamo.items.ShortlistScoreItem;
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
 * save() on a brand-new score must hand back the id it was stored under. It did not: the id was
 * generated in toItem() and never copied back, so shortlisting an application with no prior score
 * saved the row correctly and then failed to act on it with "Score not found: null".
 */
class DynamoShortlistScoreRepositorySaveTest {

    private DynamoDbTable<ShortlistScoreItem> table;
    private DynamoShortlistScoreRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        table = mock(DynamoDbTable.class);
        DynamoDbEnhancedClient enhanced = mock(DynamoDbEnhancedClient.class);
        when(enhanced.table(anyString(), any(TableSchema.class))).thenReturn((DynamoDbTable) table);
        repository = new DynamoShortlistScoreRepository(mock(DynamoDbClient.class), enhanced, "table");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void aNewScoreComesBackWithTheIdItWasStoredUnder() {
        ShortlistScore score = new ShortlistScore();
        score.setTotalScore(72.0);

        ShortlistScore saved = repository.save(score);

        ArgumentCaptor<ShortlistScoreItem> written = ArgumentCaptor.forClass(ShortlistScoreItem.class);
        verify(table).putItem(written.capture());
        assertThat(saved.getId()).isNotBlank().isEqualTo(written.getValue().getId());
    }

    @Test
    void anExistingScoreKeepsItsId() {
        ShortlistScore score = new ShortlistScore();
        score.setId("score-7");
        score.setTotalScore(72.0);

        assertThat(repository.save(score).getId()).isEqualTo("score-7");
    }
}
