package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.service.DelegationMatrixService.ApprovalStage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** HR approval is final for every requisition. Executives approve nothing. */
class DelegationMatrixServiceTest {

    private final DelegationMatrixService service = new DelegationMatrixService();

    @Test
    @DisplayName("Every band needs HR only, including above R1m and with no band at all")
    void hrOnlyWhateverTheBand() {
        for (String ceiling : new String[] {"800000", "1000000", "1100000", "50000000", null}) {
            Requisition requisition = new Requisition();
            requisition.setSalaryMax(ceiling == null ? null : new BigDecimal(ceiling));

            assertEquals(List.of(ApprovalStage.HR_MANAGER), service.requiredChain(requisition), "band " + ceiling);
        }
    }

    @Test
    @DisplayName("Only a requisition pending HR approval is awaiting a stage")
    void pendingStage() {
        for (RequisitionStatus status : RequisitionStatus.values()) {
            Requisition requisition = new Requisition();
            requisition.setStatus(status);
            if (status == RequisitionStatus.PENDING_HR_APPROVAL) {
                assertEquals(ApprovalStage.HR_MANAGER, service.pendingStage(requisition));
            } else {
                assertNull(service.pendingStage(requisition), status.name());
            }
        }
    }
}
