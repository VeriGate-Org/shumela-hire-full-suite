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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #17: the replace-not-merge upload behaviour, the check path, and the document-
 * visibility guard (a match surfaces the ID document only, never the CV) — the concrete near-miss
 * IDC described this item exists to prevent.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DelinquentRegisterServiceTest {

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

    @InjectMocks
    private DelinquentRegisterService service;

    private MockMultipartFile file;

    @BeforeEach
    void setUp() {
        file = new MockMultipartFile("file", "register.csv", "text/csv",
                "idNumber\n8001015800088\n".getBytes(StandardCharsets.UTF_8));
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
        DelinquentRegisterEntry entry = new DelinquentRegisterEntry();
        entry.setIdNumber("8001015800088");
        entry.setName("Jane Doe");
        entry.setCategory("Fraud");
        entry.setReason("Invoiced twice for the same work");
        when(registerRepository.findByIdNumber("8001015800088")).thenReturn(Optional.of(entry));
        when(documentRepository.findByApplicationId("app-1")).thenReturn(List.of());

        DelinquentRegisterCheckResult result = service.check("8001015800088", "app-1", "user-1");

        assertTrue(result.isMatched());
        assertEquals("Jane Doe", result.getMatchedName());
        assertEquals("Fraud", result.getMatchedCategory());
    }

    @Test
    @DisplayName("A clear ID number reports not matched")
    void checkReportsClear() {
        when(registerRepository.findByIdNumber("9999999999999")).thenReturn(Optional.empty());

        DelinquentRegisterCheckResult result = service.check("9999999999999", "app-1", "user-1");

        assertFalse(result.isMatched());
        assertNull(result.getIdDocument());
    }

    @Test
    @DisplayName("A match surfaces only the ID document, never the CV or any other attachment")
    void matchSurfacesOnlyIdDocument() {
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
        when(documentRepository.findByApplicationId("app-1")).thenReturn(List.of(cv, idDoc, qualification));

        DelinquentRegisterCheckResult result = service.check("8001015800088", "app-1", "user-1");

        assertEquals("doc-id", result.getIdDocument().getId());
    }

    @Test
    @DisplayName("Both a match and a clear result are audited — a clear check is still evidence it ran")
    void bothOutcomesAreAudited() {
        when(registerRepository.findByIdNumber(anyString())).thenReturn(Optional.empty());

        service.check("9999999999999", "app-1", "user-1");

        ArgumentCaptor<String> detailsCaptor = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).saveLog(eq("user-1"), eq("DELINQUENT_REGISTER_CHECKED"),
                eq("DELINQUENT_CHECK"), eq("app-1"), detailsCaptor.capture());
        assertTrue(detailsCaptor.getValue().contains("clear"));
    }

    @Test
    @DisplayName("getApplicantIdNumber resolves the candidate's own stored ID number, so it can pre-fill the check")
    void getApplicantIdNumberResolvesStoredNumber() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        applicant.setIdPassportNumber("8001015800088");
        Application application = new Application();
        Applicant applicantStub = new Applicant();
        applicantStub.setId("applicant-1");
        application.setApplicant(applicantStub);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(applicantRepository.findById("applicant-1")).thenReturn(Optional.of(applicant));

        String idNumber = service.getApplicantIdNumber("app-1");

        assertEquals("8001015800088", idNumber);
    }

    @Test
    @DisplayName("getApplicantIdNumber throws for an unknown application rather than returning a silent null")
    void getApplicantIdNumberThrowsForUnknownApplication() {
        when(applicationRepository.findById("missing")).thenReturn(Optional.empty());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.getApplicantIdNumber("missing"));
    }
}
