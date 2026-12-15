package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * No {@code JobProfile} concept existed anywhere before this — a requisition could only carry a
 * free-text description. These cases cover the minimal shape actually asked for: one file per
 * requisition, stored via the existing {@code StorageService}, downloaded via a signed URL (this
 * is a low-sensitivity internal template, not personal data, unlike a CV).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionJobProfileTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private AuditLogService auditLogService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "storageService", storageService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Requisition requisition(String id) {
        Requisition requisition = new Requisition();
        requisition.setId(id);
        requisition.setJobTitle("Dealmaker");
        return requisition;
    }

    @Test
    @DisplayName("attaching a job profile stores the file and records its key and filename")
    void attachesAJobProfile() throws Exception {
        Requisition requisition = requisition("req-1");
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
        when(storageService.store(any(), eq("job-profiles"))).thenReturn("job-profiles/abc123.pdf");

        MockMultipartFile file = new MockMultipartFile("file", "dealmaker-profile.pdf",
                "application/pdf", "content".getBytes());

        Requisition result = service.attachJobProfile("req-1", file, "user-1");

        assertEquals("job-profiles/abc123.pdf", result.getJobProfileDocumentKey());
        assertEquals("dealmaker-profile.pdf", result.getJobProfileDocumentFilename());
        verify(requisitionRepository).save(requisition);
        verify(auditLogService).saveLog(eq("user-1"), eq("REQUISITION_JOB_PROFILE_ATTACHED"),
                anyString(), eq("req-1"), anyString());
    }

    @Test
    @DisplayName("downloading a job profile returns a signed URL to the stored key")
    void downloadsAJobProfile() {
        Requisition requisition = requisition("req-1");
        requisition.setJobProfileDocumentKey("job-profiles/abc123.pdf");
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
        when(storageService.generateSignedUrl(eq("job-profiles/abc123.pdf"), any(Duration.class)))
                .thenReturn("https://signed.example/job-profiles/abc123.pdf");

        String url = service.getJobProfileDownloadUrl("req-1");

        assertEquals("https://signed.example/job-profiles/abc123.pdf", url);
    }

    @Test
    @DisplayName("a requisition with no attached job profile refuses rather than signing a null key")
    void refusesWhenNoJobProfileAttached() {
        Requisition requisition = requisition("req-1");
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));

        assertThrows(IllegalArgumentException.class, () -> service.getJobProfileDownloadUrl("req-1"));
        verifyNoInteractions(storageService);
    }
}
