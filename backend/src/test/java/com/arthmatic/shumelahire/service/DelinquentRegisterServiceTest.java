package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.DelinquentRegisterCheckResult;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DelinquentRegisterDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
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
}
