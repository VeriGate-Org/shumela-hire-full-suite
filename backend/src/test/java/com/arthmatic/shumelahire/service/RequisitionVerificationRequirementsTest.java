package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.VerificationRequirementsRequest;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers configuring the one requirement the pipeline actually enforces — moved here from
 * {@code JobPostingService} (register item #20, reopened after being closed "stays at JobPosting"):
 * deciding what must be verified is a role decision that belongs at the requisition, before a job
 * posting exists at all.
 *
 * <p>{@code RequisitionService.update()} refuses anything past {@code DRAFT}. These cover the
 * dedicated endpoint that sets verification requirements regardless of status, exactly as the
 * deleted {@code JobPostingService} tests covered the same bypass for {@code canBeEdited()}.</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionVerificationRequirementsTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private ObjectProvider<BackgroundCheckService> backgroundCheckProvider;
    @Mock private BackgroundCheckService backgroundCheckService;

    private RequisitionService service;
    private Requisition approved;

    private static Map<String, Object> code(String c) {
        return Map.of("code", c, "name", c);
    }

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "backgroundCheckService", backgroundCheckProvider);

        approved = new Requisition();
        approved.setId("req-1");
        approved.setJobTitle("Project Manager");
        approved.setStatus(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL);
        approved.setEnforceCheckCompletion(false);

        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(approved));
        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(i -> i.getArgument(0));
        when(backgroundCheckProvider.getIfAvailable()).thenReturn(backgroundCheckService);
        when(backgroundCheckService.getAvailableCheckTypes()).thenReturn(List.of(
                code("CRIMINAL_CHECK"), code("QUALIFICATION_VERIFICATION"), code("CREDIT_CHECK")));
    }

    @Test
    @DisplayName("requirements can be set on a requisition past DRAFT — the whole point")
    void setsRequirementsPastDraft() {
        // The general update path refuses this: RequisitionService.update() only allows DRAFT.
        assertThrows(IllegalStateException.class, () ->
                service.update("req-1", approved, "someone"),
                "precondition: the general edit path refuses a non-DRAFT requisition");

        service.updateVerificationRequirements("req-1",
                new VerificationRequirementsRequest(true, List.of("CRIMINAL_CHECK", "QUALIFICATION_VERIFICATION")),
                "hr-manager-1");

        assertTrue(approved.getEnforceCheckCompletion());
        assertEquals("[\"CRIMINAL_CHECK\",\"QUALIFICATION_VERIFICATION\"]", approved.getRequiredCheckTypes());
    }

    @Test
    @DisplayName("an unknown check code is refused, not stored")
    void refusesAnUnknownCheckCode() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.updateVerificationRequirements("req-1",
                        new VerificationRequirementsRequest(true, List.of("CRIMINAL_CHEK")),
                        "hr-manager-1"));

        assertTrue(thrown.getMessage().contains("CRIMINAL_CHEK"), thrown.getMessage());
        verify(requisitionRepository, never()).save(any(Requisition.class));
    }

    @Test
    @DisplayName("enforcement with nothing to check is refused — it would imply a control that is not there")
    void refusesEnforcementWithNoChecks() {
        assertThrows(IllegalArgumentException.class, () ->
                service.updateVerificationRequirements("req-1",
                        new VerificationRequirementsRequest(true, List.of()),
                        "hr-manager-1"));

        verify(requisitionRepository, never()).save(any(Requisition.class));
    }

    @Test
    @DisplayName("switching enforcement off is recorded with what it was before")
    void auditsBeforeAndAfter() {
        approved.setEnforceCheckCompletion(true);
        approved.setRequiredCheckTypes("[\"CRIMINAL_CHECK\"]");

        service.updateVerificationRequirements("req-1",
                new VerificationRequirementsRequest(false, List.of("CRIMINAL_CHECK")),
                "admin-1");

        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).saveLog(eq("admin-1"),
                eq("REQUISITION_VERIFICATION_REQUIREMENTS_UPDATED"), eq("REQUISITION"), eq("req-1"),
                detail.capture());

        assertTrue(detail.getValue().contains("enforcement on -> off"), detail.getValue());
        assertTrue(detail.getValue().contains("Project Manager"), detail.getValue());
    }

    @Test
    @DisplayName("duplicates are collapsed rather than stored twice")
    void collapsesDuplicates() {
        service.updateVerificationRequirements("req-1",
                new VerificationRequirementsRequest(true, List.of("CREDIT_CHECK", "CREDIT_CHECK")),
                "hr-manager-1");

        assertEquals("[\"CREDIT_CHECK\"]", approved.getRequiredCheckTypes());
    }

    @Test
    @DisplayName("with no verification provider wired in, configuration still works")
    void toleratesAnAbsentProvider() {
        when(backgroundCheckProvider.getIfAvailable()).thenReturn(null);

        service.updateVerificationRequirements("req-1",
                new VerificationRequirementsRequest(true, List.of("ANYTHING")),
                "hr-manager-1");

        assertTrue(approved.getEnforceCheckCompletion());
    }

    @Test
    @DisplayName("a missing requisition is not found, not a server error")
    void unknownRequisitionIsRejected() {
        when(requisitionRepository.findById("nope")).thenReturn(Optional.empty());

        assertThrows(RuntimeException.class, () ->
                service.updateVerificationRequirements("nope",
                        new VerificationRequirementsRequest(true, List.of("CREDIT_CHECK")), "admin-1"));
    }

    @Test
    @DisplayName("clearing the requirements leaves an empty list, not null")
    void clearingLeavesAnEmptyList() {
        approved.setRequiredCheckTypes("[\"CREDIT_CHECK\"]");
        approved.setEnforceCheckCompletion(true);

        service.updateVerificationRequirements("req-1",
                new VerificationRequirementsRequest(false, null), "admin-1");

        assertEquals("[]", approved.getRequiredCheckTypes());
        assertFalse(approved.getEnforceCheckCompletion());
        verify(auditLogService).saveLog(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("a recruiter can set requirements while the requisition is a DRAFT")
    void recruiterSetsRequirementsOnDraft() {
        approved.setStatus(RequisitionStatus.DRAFT);

        service.updateVerificationRequirements("req-1",
                new VerificationRequirementsRequest(true, List.of("CRIMINAL_CHECK")), "recruiter-1", true);

        assertTrue(approved.getEnforceCheckCompletion());
        assertEquals("[\"CRIMINAL_CHECK\"]", approved.getRequiredCheckTypes());
    }

    @Test
    @DisplayName("once submitted, a recruiter cannot switch the control off")
    void recruiterCannotChangeRequirementsAfterSubmission() {
        approved.setRequiredCheckTypes("[\"CRIMINAL_CHECK\"]");
        approved.setEnforceCheckCompletion(true);

        assertThrows(org.springframework.security.access.AccessDeniedException.class, () ->
                service.updateVerificationRequirements("req-1",
                        new VerificationRequirementsRequest(false, null), "recruiter-1", true));

        assertTrue(approved.getEnforceCheckCompletion());
        assertEquals("[\"CRIMINAL_CHECK\"]", approved.getRequiredCheckTypes());
        verify(requisitionRepository, never()).save(any(Requisition.class));
    }

    @Test
    @DisplayName("creating a requisition with an unknown check code is refused, not stored")
    void createRefusesAnUnknownCheckCode() {
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        Requisition draft = new Requisition();
        draft.setJobTitle("Analyst");
        draft.setRequiredCheckTypes("[\"CRIMINAL_CHEK\"]");
        draft.setEnforceCheckCompletion(true);

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> service.create(draft));

        assertTrue(thrown.getMessage().contains("CRIMINAL_CHEK"), thrown.getMessage());
        verify(requisitionRepository, never()).save(any(Requisition.class));
    }

    @Test
    @DisplayName("creating a requisition keeps valid requirements set in the form")
    void createKeepsValidRequirements() {
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        Requisition draft = new Requisition();
        draft.setJobTitle("Analyst");
        draft.setRequiredCheckTypes("[\"CREDIT_CHECK\",\"CREDIT_CHECK\"]");
        draft.setEnforceCheckCompletion(true);

        Requisition saved = service.create(draft);

        assertEquals("[\"CREDIT_CHECK\"]", saved.getRequiredCheckTypes());
        assertTrue(saved.getEnforceCheckCompletion());
    }

    private Requisition draftEdit(String requiredCheckTypes, Boolean enforce) {
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        approved.setStatus(RequisitionStatus.DRAFT);
        Requisition edit = new Requisition();
        edit.setJobTitle(approved.getJobTitle());
        edit.setRequiredCheckTypes(requiredCheckTypes);
        edit.setEnforceCheckCompletion(enforce);
        return edit;
    }

    @Test
    @DisplayName("editing a draft through the form stores its verification step, and audits it")
    void draftEditStoresVerificationRequirements() {
        Requisition edit = draftEdit("[\"CRIMINAL_CHECK\"]", true);

        service.update("req-1", edit, "recruiter-1");

        assertEquals("[\"CRIMINAL_CHECK\"]", approved.getRequiredCheckTypes());
        assertTrue(approved.getEnforceCheckCompletion());
        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).saveLog(anyString(), eq("REQUISITION_UPDATED"), anyString(), anyString(), details.capture());
        assertTrue(details.getValue().contains("required checks: [] -> [CRIMINAL_CHECK]"), details.getValue());
        assertTrue(details.getValue().contains("check enforcement: off -> on"), details.getValue());
    }

    @Test
    @DisplayName("a draft edit that does not send the verification fields leaves them alone")
    void draftEditWithoutVerificationFieldsKeepsThem() {
        approved.setRequiredCheckTypes("[\"CREDIT_CHECK\"]");
        approved.setEnforceCheckCompletion(true);
        Requisition edit = draftEdit(null, null);

        service.update("req-1", edit, "recruiter-1");

        assertEquals("[\"CREDIT_CHECK\"]", approved.getRequiredCheckTypes());
        assertTrue(approved.getEnforceCheckCompletion());
    }

    @Test
    @DisplayName("a draft edit with an unknown check code is refused as a whole")
    void draftEditRefusesAnUnknownCheckCode() {
        Requisition edit = draftEdit("[\"CRIMINAL_CHEK\"]", true);
        edit.setJobTitle("Renamed");

        assertThrows(IllegalArgumentException.class, () -> service.update("req-1", edit, "recruiter-1"));

        verify(requisitionRepository, never()).save(any(Requisition.class));
    }
}
