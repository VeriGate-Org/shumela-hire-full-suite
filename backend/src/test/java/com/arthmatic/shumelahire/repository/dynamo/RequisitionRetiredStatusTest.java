package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.repository.dynamo.items.RequisitionItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/** Requisitions left at the removed executive stage must reach HR, not vanish or fail to load. */
class RequisitionRetiredStatusTest {

    private DynamoRequisitionRepository repository;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        repository = spy(new DynamoRequisitionRepository(
                mock(DynamoDbClient.class), mock(DynamoDbEnhancedClient.class), "table"));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static RequisitionItem stored(String status) {
        RequisitionItem item = new RequisitionItem();
        item.setId("r1");
        item.setStatus(status);
        item.setPendingApproverId("someone");
        return item;
    }

    @Test
    @DisplayName("A retired status loads as pending HR, without the Executive it was forwarded to")
    void retiredStatusLoadsAsPendingHr() {
        for (String status : List.of("PENDING_EXECUTIVE_APPROVAL", "PENDING_HR_AND_EXECUTIVE_APPROVAL")) {
            Requisition loaded = repository.toEntity(stored(status));
            assertThat(loaded.getStatus()).isEqualTo(RequisitionStatus.PENDING_HR_APPROVAL);
            assertThat(loaded.getPendingApproverId()).isNull();
        }
        assertThat(repository.toEntity(stored("PENDING_HR_APPROVAL")).getPendingApproverId()).isEqualTo("someone");
    }

    @Test
    @DisplayName("Asking for pending HR also finds those stored under a retired status")
    void pendingHrIncludesRetired() {
        doReturn(List.of()).when(repository).queryGsiAll(anyString(), anyString());
        doReturn(List.of(requisition("hr", 1))).when(repository)
                .queryGsiAll("GSI1", "REQ_STATUS#idc#PENDING_HR_APPROVAL");
        doReturn(List.of(requisition("exec", 3))).when(repository)
                .queryGsiAll("GSI1", "REQ_STATUS#idc#PENDING_EXECUTIVE_APPROVAL");
        doReturn(List.of(requisition("both", 2))).when(repository)
                .queryGsiAll("GSI1", "REQ_STATUS#idc#PENDING_HR_AND_EXECUTIVE_APPROVAL");

        assertThat(repository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .extracting(Requisition::getId).containsExactly("exec", "both", "hr");
        assertThat(repository.countByStatus(RequisitionStatus.PENDING_HR_APPROVAL)).isEqualTo(3);
        assertThat(repository.countByStatus(RequisitionStatus.APPROVED)).isZero();
    }

    private static Requisition requisition(String id, int day) {
        Requisition requisition = new Requisition();
        requisition.setId(id);
        requisition.setCreatedAt(LocalDateTime.of(2026, 12, day, 9, 0));
        return requisition;
    }
}
