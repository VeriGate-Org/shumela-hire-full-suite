package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Only a DRAFT requisition can be re-opened for editing from the frontend — enforced here too,
 * not just hidden behind the UI's own Edit button, since a direct PUT bypasses that entirely.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionUpdateGuardTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private AuditLogService auditLogService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Requisition requisition(RequisitionStatus status) {
        Requisition r = new Requisition();
        r.setId("req-1");
        r.setJobTitle("Dealmaker");
        r.setStatus(status);
        return r;
    }

    @Test
    @DisplayName("update() refuses a non-DRAFT requisition")
    void refusesNonDraft() {
        when(requisitionRepository.findById("req-1"))
                .thenReturn(Optional.of(requisition(RequisitionStatus.APPROVED)));

        Requisition attemptedChange = requisition(RequisitionStatus.APPROVED);
        attemptedChange.setJobTitle("Senior Dealmaker");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.update("req-1", attemptedChange, "user-1"));
        assertEquals("Requisition can only be edited while in DRAFT status (current: APPROVED)", ex.getMessage());
    }

    @Test
    @DisplayName("update() succeeds for a DRAFT requisition")
    void succeedsForDraft() {
        when(requisitionRepository.findById("req-1"))
                .thenReturn(Optional.of(requisition(RequisitionStatus.DRAFT)));

        Requisition updated = requisition(RequisitionStatus.DRAFT);
        updated.setJobTitle("Senior Dealmaker");

        Requisition saved = service.update("req-1", updated, "user-1");

        assertEquals("Senior Dealmaker", saved.getJobTitle());
    }
}
