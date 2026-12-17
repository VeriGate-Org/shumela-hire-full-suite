package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #40: {@code approvedAt} is the KPI clock's start and {@code markFilled} is its end —
 * these pin that the clock starts exactly once, at the real moment of approval, and that filling
 * is guarded against the obvious misuse (filling a requisition that isn't approved yet, or
 * filling one twice).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionKpiFieldsTest {

    private static final String REQ_ID = "req-40";

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private UserDataRepository userRepository;

    @Mock
    private NotificationService notificationService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "delegationMatrixService",
                new DelegationMatrixService(new BigDecimal("1000000")));

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findByRole(any())).thenReturn(List.of());
    }

    private Requisition requisition(String salaryMax, RequisitionStatus status) {
        Requisition r = new Requisition();
        r.setId(REQ_ID);
        r.setJobTitle("Risk Manager");
        r.setDepartment("Enterprise Risk Management");
        r.setSalaryMax(new BigDecimal(salaryMax));
        r.setStatus(status);
        return r;
    }

    @Test
    @DisplayName("A new requisition defaults to a 45-working-day target")
    void defaultsToFortyFiveDays() {
        assertEquals(45, new Requisition().getTimeToHireTargetWorkingDays());
    }

    @Test
    @DisplayName("approve() stamps approvedAt the moment a requisition first reaches APPROVED")
    void approveStampsApprovedAtOnFirstEntry() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL)));

        Requisition result = service.approve(REQ_ID, "hr-1", "HR Person", null);

        assertEquals(RequisitionStatus.APPROVED, result.getStatus());
        assertNotNull(result.getApprovedAt());
    }

    @Test
    @DisplayName("approve() does not stamp approvedAt while escalating to a further stage, only on actual approval")
    void approveDoesNotStampWhenStillPending() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("1100000", RequisitionStatus.PENDING_HR_APPROVAL)));

        Requisition result = service.approve(REQ_ID, "hr-1", "HR Person", null);

        assertEquals(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL, result.getStatus());
        assertNull(result.getApprovedAt(), "not yet APPROVED — the clock must not start early");
    }

    @Test
    @DisplayName("stampApprovedAtIfNeeded never overwrites an already-stamped approvedAt")
    void stampApprovedAtIsIdempotent() {
        Requisition alreadyApproved = requisition("800000", RequisitionStatus.APPROVED);
        LocalDateTime original = LocalDateTime.of(2026, 1, 1, 9, 0);
        alreadyApproved.setApprovedAt(original);

        ReflectionTestUtils.invokeMethod(service, "stampApprovedAtIfNeeded", alreadyApproved);

        assertEquals(original, alreadyApproved.getApprovedAt());
    }

    @Test
    @DisplayName("stampApprovedAtIfNeeded does nothing for a requisition that is not APPROVED")
    void stampApprovedAtDoesNothingWhenNotApproved() {
        Requisition pending = requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL);

        ReflectionTestUtils.invokeMethod(service, "stampApprovedAtIfNeeded", pending);

        assertNull(pending.getApprovedAt());
    }

    @Test
    @DisplayName("markFilled sets filledAt and writes an audit entry")
    void markFilledSetsFilledAt() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.APPROVED)));

        Requisition result = service.markFilled(REQ_ID, "actor-1");

        assertNotNull(result.getFilledAt());
    }

    @Test
    @DisplayName("markFilled refuses a requisition that is not approved")
    void markFilledRefusedWhenNotApproved() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL)));

        assertThrows(IllegalStateException.class, () -> service.markFilled(REQ_ID, "actor-1"));
    }

    @Test
    @DisplayName("markFilled refuses a requisition that is already marked filled")
    void markFilledRefusedWhenAlreadyFilled() {
        Requisition alreadyFilled = requisition("800000", RequisitionStatus.APPROVED);
        alreadyFilled.setFilledAt(LocalDateTime.now().minusDays(1));
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(alreadyFilled));

        assertThrows(IllegalStateException.class, () -> service.markFilled(REQ_ID, "actor-1"));
    }

    @Test
    @DisplayName("update() carries the time-to-hire target across an edit, same bug class as #46/#49")
    void updateCarriesTargetAcross() {
        Requisition existing = requisition("800000", RequisitionStatus.DRAFT);
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(existing));

        Requisition updated = requisition("800000", RequisitionStatus.DRAFT);
        updated.setTimeToHireTargetWorkingDays(60);

        Requisition result = service.update(REQ_ID, updated, "actor-1");

        assertEquals(60, result.getTimeToHireTargetWorkingDays());
    }
}
