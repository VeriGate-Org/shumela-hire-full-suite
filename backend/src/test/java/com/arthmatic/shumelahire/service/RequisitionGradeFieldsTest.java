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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #46: {@code Requisition} had no {@code jobGrade}/{@code occupationalLevel}/
 * {@code contractDuration}, and separately, {@code update()}'s explicit field-copy list already
 * silently dropped {@code jobProfileId}/{@code jobProfileVersionNumber} on an edit-mode save —
 * only {@code create()} ever persisted them. Picking a job profile while editing a DRAFT
 * requisition and saving would therefore lose the carried-over data. These pin both fixes.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionGradeFieldsTest {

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

    private Requisition draftRequisition() {
        Requisition r = new Requisition();
        r.setId("req-1");
        r.setJobTitle("Dealmaker");
        r.setStatus(RequisitionStatus.DRAFT);
        return r;
    }

    @Test
    @DisplayName("create() persists jobGrade, occupationalLevel and contractDuration")
    void createPersistsGradeFields() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Dealmaker");
        requisition.setJobGrade("P-Band");
        requisition.setOccupationalLevel("Skilled Technical");
        requisition.setContractDuration("12 months");

        Requisition saved = service.create(requisition);

        assertEquals("P-Band", saved.getJobGrade());
        assertEquals("Skilled Technical", saved.getOccupationalLevel());
        assertEquals("12 months", saved.getContractDuration());
    }

    @Test
    @DisplayName("update() on a DRAFT carries jobProfileId/jobGrade/occupationalLevel/contractDuration across — previously silently dropped")
    void updateCarriesJobProfileAndGradeFieldsAcross() {
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(draftRequisition()));

        Requisition updated = draftRequisition();
        updated.setJobProfileId("profile-1");
        updated.setJobProfileVersionNumber(3);
        updated.setJobGrade("P-Band");
        updated.setOccupationalLevel("Skilled Technical");
        updated.setContractDuration("12 months");

        Requisition saved = service.update("req-1", updated, "user-1");

        assertEquals("profile-1", saved.getJobProfileId());
        assertEquals(3, saved.getJobProfileVersionNumber());
        assertEquals("P-Band", saved.getJobGrade());
        assertEquals("Skilled Technical", saved.getOccupationalLevel());
        assertEquals("12 months", saved.getContractDuration());
    }
}
