package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.VerificationRequirementsRequest;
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

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #82's pipeline-gate field — {@code Requisition.requiredReferenceCheckCount} — must be
 * rejected server-side when nonsensical, on every path that can set it: creation, the general
 * DRAFT edit, and the dedicated verification-requirements endpoint. Confirmed with Arthur 21 Dec:
 * not just a frontend form constraint.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReferenceCheckCountValidationTest {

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
        r.setJobTitle("Talent Acquisition Specialist");
        r.setStatus(RequisitionStatus.DRAFT);
        return r;
    }

    // ── create() ──────────────────────────────────────────────

    @Test
    @DisplayName("create() persists a valid requiredReferenceCheckCount")
    void create_persistsValidCount() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Role");
        requisition.setRequiredReferenceCheckCount(3);

        Requisition saved = service.create(requisition);

        assertEquals(3, saved.getRequiredReferenceCheckCount());
    }

    @Test
    @DisplayName("create() rejects zero")
    void create_rejectsZero() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Role");
        requisition.setRequiredReferenceCheckCount(0);

        assertThrows(IllegalArgumentException.class, () -> service.create(requisition));
    }

    @Test
    @DisplayName("create() rejects a negative count")
    void create_rejectsNegative() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Role");
        requisition.setRequiredReferenceCheckCount(-1);

        assertThrows(IllegalArgumentException.class, () -> service.create(requisition));
    }

    @Test
    @DisplayName("create() rejects anything above 10")
    void create_rejectsAboveTen() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Role");
        requisition.setRequiredReferenceCheckCount(11);

        assertThrows(IllegalArgumentException.class, () -> service.create(requisition));
    }

    @Test
    @DisplayName("create() leaves the count null (defaults to 2 at enforcement time) when never set")
    void create_leavesUnsetAsNull() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Role");

        Requisition saved = service.create(requisition);

        assertNull(saved.getRequiredReferenceCheckCount());
    }

    // ── updateVerificationRequirements() — the dedicated, post-DRAFT-editable endpoint ──────────────────────────────

    @Test
    @DisplayName("updateVerificationRequirements persists a valid count, settable by HR after DRAFT")
    void updateVerificationRequirements_persistsValidCount() {
        Requisition existing = draftRequisition();
        existing.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        VerificationRequirementsRequest request = new VerificationRequirementsRequest(false, List.of());
        request.setRequiredReferenceCheckCount(5);

        Requisition saved = service.updateVerificationRequirements("req-1", request, "hr-user", false);

        assertEquals(5, saved.getRequiredReferenceCheckCount());
    }

    @Test
    @DisplayName("updateVerificationRequirements rejects an out-of-range count before it ever reaches storage")
    void updateVerificationRequirements_rejectsOutOfRange() {
        Requisition existing = draftRequisition();
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        VerificationRequirementsRequest request = new VerificationRequirementsRequest(false, List.of());
        request.setRequiredReferenceCheckCount(0);

        assertThrows(IllegalArgumentException.class, () ->
                service.updateVerificationRequirements("req-1", request, "hr-user", true));
    }

    @Test
    @DisplayName("updateVerificationRequirements with null resets the count back to the default, not a no-op")
    void updateVerificationRequirements_nullResetsToDefault() {
        Requisition existing = draftRequisition();
        existing.setRequiredReferenceCheckCount(7);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        VerificationRequirementsRequest request = new VerificationRequirementsRequest(false, List.of());
        // requiredReferenceCheckCount left null on the request

        Requisition saved = service.updateVerificationRequirements("req-1", request, "hr-user", true);

        assertNull(saved.getRequiredReferenceCheckCount());
    }

    // ── update() — the general DRAFT edit path ──────────────────────────────

    @Test
    @DisplayName("The general DRAFT edit path also validates and persists the count")
    void update_draftEdit_validatesAndPersists() {
        Requisition existing = draftRequisition();
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        Requisition updated = new Requisition();
        updated.setJobTitle("Talent Acquisition Specialist");
        updated.setRequiredReferenceCheckCount(4);

        Requisition saved = service.update("req-1", updated, "recruiter-1");

        assertEquals(4, saved.getRequiredReferenceCheckCount());
    }

    @Test
    @DisplayName("The general DRAFT edit path rejects an out-of-range count too, not just the dedicated endpoint")
    void update_draftEdit_rejectsOutOfRange() {
        Requisition existing = draftRequisition();
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        Requisition updated = new Requisition();
        updated.setJobTitle("Talent Acquisition Specialist");
        updated.setRequiredReferenceCheckCount(20);

        assertThrows(IllegalArgumentException.class, () -> service.update("req-1", updated, "recruiter-1"));
    }

    @Test
    @DisplayName("Omitting the field entirely on a DRAFT edit leaves a previously-set count untouched")
    void update_draftEdit_omittedFieldLeavesExistingValueAlone() {
        Requisition existing = draftRequisition();
        existing.setRequiredReferenceCheckCount(6);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        Requisition updated = new Requisition();
        updated.setJobTitle("Talent Acquisition Specialist");
        // requiredReferenceCheckCount left null — must NOT reset to default here, unlike the
        // dedicated endpoint's unconditional-overwrite behaviour.

        Requisition saved = service.update("req-1", updated, "recruiter-1");

        assertEquals(6, saved.getRequiredReferenceCheckCount());
    }
}
