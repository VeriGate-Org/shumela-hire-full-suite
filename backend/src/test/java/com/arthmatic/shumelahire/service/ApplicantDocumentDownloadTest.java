package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.DemographicsAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A candidate can open the documents on their own profile, and only those. */
@ExtendWith(MockitoExtension.class)
class ApplicantDocumentDownloadTest {

    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private DocumentDataRepository documentRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private FileStorageService fileStorageService;
    @Mock private UserDataRepository userRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private DemographicsAccess demographicsAccess;

    private ApplicantService service;

    @BeforeEach
    void setUp() {
        service = new ApplicantService(applicantRepository, documentRepository, auditLogService,
                fileStorageService, userRepository, applicationRepository, demographicsAccess);
    }

    private static Document documentOf(String applicantId) {
        Applicant owner = new Applicant();
        owner.setId(applicantId);
        Document doc = new Document();
        doc.setApplicant(owner);
        doc.setUrl("uploads/key.pdf");
        doc.setFilename("cv.pdf");
        doc.setContentType("application/pdf");
        doc.setType(DocumentType.CV);
        return doc;
    }

    @Test
    void returnsTheOwnersDocumentWithItsNameAndType() throws Exception {
        when(documentRepository.findById("d1")).thenReturn(Optional.of(documentOf("applicant-7")));
        when(fileStorageService.download("uploads/key.pdf")).thenReturn(new byte[] {1, 2, 3});

        ApplicantService.DocumentFile file = service.downloadDocument("applicant-7", "d1");

        assertThat(file.bytes()).containsExactly(1, 2, 3);
        assertThat(file.filename()).isEqualTo("cv.pdf");
        assertThat(file.contentType()).isEqualTo("application/pdf");
    }

    @Test
    void refusesSomeoneElsesDocumentWithoutReadingIt() throws Exception {
        when(documentRepository.findById("d1")).thenReturn(Optional.of(documentOf("someone-else")));

        assertThrows(IllegalArgumentException.class, () -> service.downloadDocument("applicant-7", "d1"));
        verify(fileStorageService, never()).download(anyString());
    }
}
