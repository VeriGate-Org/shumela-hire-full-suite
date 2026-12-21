package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.DelinquentRegisterCheckResult;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.DelinquentRegisterCheckRecord;
import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DelinquentRegisterCheckRecordDataRepository;
import com.arthmatic.shumelahire.repository.DelinquentRegisterDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #17: the replace-not-merge upload behaviour, the check path, and the document-
 * visibility guard (a match surfaces the ID document only, never the CV) — the concrete near-miss
 * IDC described this item exists to prevent. Also covers the ID number never being supplied by
 * the caller: {@code check()} resolves it from the candidate's own stored profile, and refuses
 * outright when nothing is on file.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DelinquentRegisterServiceTest {

    private static final String APP_ID = "app-1";
    private static final String APPLICANT_ID = "applicant-1";

    @Mock
    private DelinquentRegisterDataRepository registerRepository;

    @Mock
    private DocumentDataRepository documentRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private DelinquentRegisterFileParser parser;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    @Mock
    private DelinquentRegisterCheckRecordDataRepository checkRecordRepository;

    @Mock
    private ApplicationJobPostingResolver jobPostingResolver;

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @InjectMocks
    private DelinquentRegisterService service;

    private MockMultipartFile file;

    @BeforeEach
    void setUp() {
        file = new MockMultipartFile("file", "register.csv", "text/csv",
                "idNumber\n8001015800088\n".getBytes(StandardCharsets.UTF_8));
    }

    /** Wires an application whose candidate's stored ID number resolves to {@code idNumber}. */
    private void candidateWithIdNumber(String idNumber) {
        Applicant applicantStub = new Applicant();
        applicantStub.setId(APPLICANT_ID);
        Application application = new Application();
        application.setApplicant(applicantStub);
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(application));

        Applicant storedApplicant = new Applicant();
        storedApplicant.setId(APPLICANT_ID);
        storedApplicant.setIdPassportNumber(idNumber);
        when(applicantRepository.findById(APPLICANT_ID)).thenReturn(Optional.of(storedApplicant));
    }

    @Test
    @DisplayName("Uploading replaces the register — an entry absent from the new file is gone, not merged")
    void uploadReplacesRatherThanMerges() throws Exception {
        DelinquentRegisterEntry oldEntry = new DelinquentRegisterEntry();
        oldEntry.setId("old-1");
        oldEntry.setIdNumber("1111111111111");

        DelinquentRegisterEntry newEntry = new DelinquentRegisterEntry();
        newEntry.setIdNumber("8001015800088");

        when(registerRepository.findAll()).thenReturn(List.of(oldEntry));
        when(parser.parse(file)).thenReturn(List.of(newEntry));
        when(registerRepository.saveAll(List.of(newEntry))).thenReturn(List.of(newEntry));

        List<DelinquentRegisterEntry> saved = service.replaceRegister(file, "user-1");

        verify(registerRepository).deleteById("old-1");
        assertEquals(1, saved.size());
        assertEquals("8001015800088", saved.get(0).getIdNumber());
    }

    @Test
    @DisplayName("Uploading audits who did it and how many entries landed")
    void uploadAudits() throws Exception {
        when(registerRepository.findAll()).thenReturn(List.of());
        when(parser.parse(file)).thenReturn(List.of());
        when(registerRepository.saveAll(List.of())).thenReturn(List.of());

        service.replaceRegister(file, "user-1");

        verify(auditLogService).saveLog(eq("user-1"), eq("DELINQUENT_REGISTER_UPLOADED"),
                eq("DELINQUENT_REGISTER"), anyString(), anyString());
    }

    @Test
    @DisplayName("A matching ID number reports matched, with the entry's own details")
    void checkReportsMatch() {
        candidateWithIdNumber("8001015800088");
        DelinquentRegisterEntry entry = new DelinquentRegisterEntry();
        entry.setIdNumber("8001015800088");
        entry.setName("Jane Doe");
        entry.setCategory("Fraud");
        entry.setReason("Invoiced twice for the same work");
        when(registerRepository.findByIdNumber("8001015800088")).thenReturn(Optional.of(entry));
        when(documentRepository.findByApplicationId(APP_ID)).thenReturn(List.of());

        DelinquentRegisterCheckResult result = service.check(APP_ID, "user-1");

        assertTrue(result.isMatched());
        assertEquals("Jane Doe", result.getMatchedName());
        assertEquals("Fraud", result.getMatchedCategory());
    }

    @Test
    @DisplayName("A clear ID number reports not matched")
    void checkReportsClear() {
        candidateWithIdNumber("9999999999999");
        when(registerRepository.findByIdNumber("9999999999999")).thenReturn(Optional.empty());

        DelinquentRegisterCheckResult result = service.check(APP_ID, "user-1");

        assertFalse(result.isMatched());
        assertNull(result.getIdDocument());
    }

    @Test
    @DisplayName("A match surfaces only the ID document, never the CV or any other attachment")
    void matchSurfacesOnlyIdDocument() {
        candidateWithIdNumber("8001015800088");
        DelinquentRegisterEntry entry = new DelinquentRegisterEntry();
        entry.setIdNumber("8001015800088");
        when(registerRepository.findByIdNumber("8001015800088")).thenReturn(Optional.of(entry));

        Document cv = new Document();
        cv.setId("doc-cv");
        cv.setType(DocumentType.CV);
        Document idDoc = new Document();
        idDoc.setId("doc-id");
        idDoc.setType(DocumentType.ID_DOCUMENT);
        Document qualification = new Document();
        qualification.setId("doc-qual");
        qualification.setType(DocumentType.QUALIFICATION);
        when(documentRepository.findByApplicationId(APP_ID)).thenReturn(List.of(cv, idDoc, qualification));

        DelinquentRegisterCheckResult result = service.check(APP_ID, "user-1");

        assertEquals("doc-id", result.getIdDocument().getId());
    }

    @Test
    @DisplayName("Both a match and a clear result are audited — a clear check is still evidence it ran")
    void bothOutcomesAreAudited() {
        candidateWithIdNumber("9999999999999");
        when(registerRepository.findByIdNumber(anyString())).thenReturn(Optional.empty());

        service.check(APP_ID, "user-1");

        ArgumentCaptor<String> detailsCaptor = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).saveLog(eq("user-1"), eq("DELINQUENT_REGISTER_CHECKED"),
                eq("DELINQUENT_CHECK"), eq(APP_ID), detailsCaptor.capture());
        assertTrue(detailsCaptor.getValue().contains("clear"));
    }

    @Test
    @DisplayName("The ID number is resolved from the candidate's own profile, never supplied by the caller")
    void checkResolvesIdNumberFromStoredProfile() {
        candidateWithIdNumber("8001015800088");
        when(registerRepository.findByIdNumber("8001015800088")).thenReturn(Optional.empty());

        service.check(APP_ID, "user-1");

        verify(registerRepository).findByIdNumber("8001015800088");
    }

    @Test
    @DisplayName("No ID number on file refuses the check outright — no fallback, no manual entry")
    void checkRefusesWhenNoIdNumberOnFile() {
        Applicant applicantStub = new Applicant();
        applicantStub.setId(APPLICANT_ID);
        Application application = new Application();
        application.setApplicant(applicantStub);
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(application));
        Applicant storedApplicantWithNoId = new Applicant();
        storedApplicantWithNoId.setId(APPLICANT_ID);
        when(applicantRepository.findById(APPLICANT_ID)).thenReturn(Optional.of(storedApplicantWithNoId));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.check(APP_ID, "user-1"));

        assertTrue(ex.getMessage().contains("No ID number on file"));
        verify(registerRepository, never()).findByIdNumber(anyString());
        verify(auditLogService, never()).saveLog(anyString(), eq("DELINQUENT_REGISTER_CHECKED"),
                anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("An unknown application fails rather than silently checking nothing")
    void checkThrowsForUnknownApplication() {
        when(applicationRepository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.check("missing", "user-1"));
    }

    @Test
    @DisplayName("Checking consults the lifecycle guard with the expected stage range before resolving the ID number")
    void checkConsultsLifecycleGuard() {
        candidateWithIdNumber("8001015800088");
        when(registerRepository.findByIdNumber(anyString())).thenReturn(Optional.empty());

        service.check(APP_ID, "user-1");

        verify(applicationLifecycleGuard).requireStageWithin(
                any(Application.class), eq(com.arthmatic.shumelahire.entity.PipelineStage.FINAL_INTERVIEW),
                eq(com.arthmatic.shumelahire.entity.PipelineStage.BACKGROUND_CHECK),
                eq("run a delinquent-register check"));
    }

    @Test
    @DisplayName("A guard refusal (wrong stage) blocks the check outright — the register is never even consulted")
    void checkRefusedByLifecycleGuard() {
        candidateWithIdNumber("8001015800088");
        org.mockito.Mockito.doThrow(new IllegalStateException("Cannot run a delinquent-register check at this stage."))
                .when(applicationLifecycleGuard)
                .requireStageWithin(any(), any(), any(), anyString());

        assertThrows(IllegalStateException.class, () -> service.check(APP_ID, "user-1"));

        verify(registerRepository, never()).findByIdNumber(anyString());
    }

    @Test
    @DisplayName("Register #84: a matched check persists a record carrying the match's own details")
    void checkPersistsRecordOnMatch() {
        candidateWithIdNumber("8001015800088");
        DelinquentRegisterEntry entry = new DelinquentRegisterEntry();
        entry.setIdNumber("8001015800088");
        entry.setName("Jane Doe");
        entry.setCategory("Fraud");
        entry.setReason("Invoiced twice for the same work");
        when(registerRepository.findByIdNumber("8001015800088")).thenReturn(Optional.of(entry));
        when(documentRepository.findByApplicationId(APP_ID)).thenReturn(List.of());

        service.check(APP_ID, "user-1");

        ArgumentCaptor<DelinquentRegisterCheckRecord> captor =
                ArgumentCaptor.forClass(DelinquentRegisterCheckRecord.class);
        verify(checkRecordRepository).save(captor.capture());
        DelinquentRegisterCheckRecord record = captor.getValue();
        assertTrue(record.isMatched());
        assertEquals("Jane Doe", record.getMatchedName());
        assertEquals("Fraud", record.getMatchedCategory());
        assertEquals("Invoiced twice for the same work", record.getMatchedReason());
        assertEquals("user-1", record.getCheckedByUserId());
    }

    @Test
    @DisplayName("Register #84: a clear check still persists a record — clear is evidence it ran, not an absence of one")
    void checkPersistsRecordOnClear() {
        candidateWithIdNumber("9999999999999");
        when(registerRepository.findByIdNumber("9999999999999")).thenReturn(Optional.empty());

        service.check(APP_ID, "user-1");

        ArgumentCaptor<DelinquentRegisterCheckRecord> captor =
                ArgumentCaptor.forClass(DelinquentRegisterCheckRecord.class);
        verify(checkRecordRepository).save(captor.capture());
        assertFalse(captor.getValue().isMatched());
        assertEquals("user-1", captor.getValue().getCheckedByUserId());
    }

    private Application applicationWithId(String id) {
        Application application = new Application();
        application.setId(id);
        return application;
    }

    private void requisitionRequires(Application application, boolean enforce) {
        JobPosting jobPosting = new JobPosting();
        jobPosting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(jobPosting));

        Requisition requisition = new Requisition();
        requisition.setEnforceDelinquentCheckCompletion(enforce);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
    }

    @Test
    @DisplayName("Pipeline gate: passes when the check was never required and never run")
    void enforceDelinquentCheckCompletion_passesWhenNeverRequiredAndNeverChecked() {
        Application application = applicationWithId(APP_ID);
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.empty());
        when(checkRecordRepository.findLatestByApplicationId(APP_ID)).thenReturn(Optional.empty());

        assertDoesNotThrowGate(() -> service.enforceDelinquentCheckCompletion(application));
    }

    @Test
    @DisplayName("Pipeline gate: throws when the requisition requires a check and none has been run")
    void enforceDelinquentCheckCompletion_throwsWhenRequiredAndNeverChecked() {
        Application application = applicationWithId(APP_ID);
        requisitionRequires(application, true);
        when(checkRecordRepository.findLatestByApplicationId(APP_ID)).thenReturn(Optional.empty());

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.enforceDelinquentCheckCompletion(application));
        assertTrue(ex.getMessage().contains("none has been run"));
    }

    @Test
    @DisplayName("Pipeline gate: passes when required and the latest run came back clear")
    void enforceDelinquentCheckCompletion_passesWhenRequiredAndClear() {
        Application application = applicationWithId(APP_ID);
        requisitionRequires(application, true);
        DelinquentRegisterCheckRecord clearRecord = new DelinquentRegisterCheckRecord();
        clearRecord.setMatched(false);
        when(checkRecordRepository.findLatestByApplicationId(APP_ID)).thenReturn(Optional.of(clearRecord));

        assertDoesNotThrowGate(() -> service.enforceDelinquentCheckCompletion(application));
    }

    @Test
    @DisplayName("Pipeline gate: a matched latest run blocks even when the requisition does not require the check at all")
    void enforceDelinquentCheckCompletion_throwsOnMatchRegardlessOfRequiredFlag() {
        Application application = applicationWithId(APP_ID);
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.empty());
        DelinquentRegisterCheckRecord matchedRecord = new DelinquentRegisterCheckRecord();
        matchedRecord.setMatched(true);
        when(checkRecordRepository.findLatestByApplicationId(APP_ID)).thenReturn(Optional.of(matchedRecord));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.enforceDelinquentCheckCompletion(application));
        assertTrue(ex.getMessage().contains("returned a match"));
    }

    @Test
    @DisplayName("summaryFor reports required/checked/matched per application, batched")
    void summaryFor_reflectsRequiredCheckedAndMatched() {
        Application application = applicationWithId(APP_ID);
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(application));
        requisitionRequires(application, true);
        DelinquentRegisterCheckRecord clearRecord = new DelinquentRegisterCheckRecord();
        clearRecord.setMatched(false);
        when(checkRecordRepository.findLatestByApplicationId(APP_ID)).thenReturn(Optional.of(clearRecord));

        Map<String, DelinquentRegisterService.DelinquentCheckSummary> summaries =
                service.summaryFor(List.of(APP_ID));

        DelinquentRegisterService.DelinquentCheckSummary summary = summaries.get(APP_ID);
        assertTrue(summary.required());
        assertTrue(summary.checked());
        assertFalse(summary.matched());
    }

    /** {@code DelinquentRegisterService} methods are {@code @Transactional}, which Mockito's plain
     *  unit test does not wrap — {@code assertDoesNotThrow} alone is enough here, this wrapper just
     *  keeps the gate tests' intent readable next to their throwing counterparts. */
    private void assertDoesNotThrowGate(org.junit.jupiter.api.function.Executable executable) {
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(executable);
    }
}
