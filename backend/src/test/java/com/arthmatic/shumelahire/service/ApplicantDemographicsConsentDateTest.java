package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicantCreateRequest;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.DemographicsAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #52: {@code Applicant.demographicsConsentDate} existed and the consent flag was
 * captured, but nothing in {@code ApplicantService} ever wrote the date — only the post-hire
 * {@code Employee} record got one, via {@code EmployeeService}. These pin the fix.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicantDemographicsConsentDateTest {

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
        when(applicantRepository.save(any(Applicant.class))).thenAnswer(c -> c.getArgument(0));
    }

    private static ApplicantCreateRequest requestWithConsent(Boolean consent) {
        ApplicantCreateRequest request = new ApplicantCreateRequest();
        request.setName("Thabo");
        request.setSurname("Nkosi");
        request.setEmail("t.nkosi@example.com");
        request.setDemographicsConsent(consent);
        return request;
    }

    @Test
    @DisplayName("creating an applicant with consent=true stamps the consent date")
    void createWithConsentStampsDate() {
        service.createApplicant(requestWithConsent(true));

        var captor = org.mockito.ArgumentCaptor.forClass(Applicant.class);
        org.mockito.Mockito.verify(applicantRepository).save(captor.capture());
        assertNotNull(captor.getValue().getDemographicsConsentDate());
    }

    @Test
    @DisplayName("creating an applicant with consent=false does not stamp a date")
    void createWithoutConsentLeavesDateNull() {
        service.createApplicant(requestWithConsent(false));

        var captor = org.mockito.ArgumentCaptor.forClass(Applicant.class);
        org.mockito.Mockito.verify(applicantRepository).save(captor.capture());
        assertNull(captor.getValue().getDemographicsConsentDate());
    }

    @Test
    @DisplayName("granting consent for the first time on update stamps the date")
    void updateGrantingConsentFirstTimeStampsDate() {
        Applicant stored = new Applicant();
        stored.setId("a1");
        stored.setEmail("t.nkosi@example.com");
        stored.setDemographicsConsent(false);
        when(applicantRepository.findById("a1")).thenReturn(Optional.of(stored));
        when(demographicsAccess.mayView(any(), any())).thenReturn(true);

        service.updateApplicant("a1", requestWithConsent(true), null);

        assertNotNull(stored.getDemographicsConsentDate());
    }

    @Test
    @DisplayName("re-submitting consent=true on update does not overwrite the original consent date")
    void updateDoesNotOverwriteExistingConsentDate() {
        LocalDateTime originalDate = LocalDateTime.of(2026, 1, 1, 9, 0);
        Applicant stored = new Applicant();
        stored.setId("a1");
        stored.setEmail("t.nkosi@example.com");
        stored.setDemographicsConsent(true);
        stored.setDemographicsConsentDate(originalDate);
        when(applicantRepository.findById("a1")).thenReturn(Optional.of(stored));
        when(demographicsAccess.mayView(any(), any())).thenReturn(true);

        service.updateApplicant("a1", requestWithConsent(true), null);

        assertEquals(originalDate, stored.getDemographicsConsentDate());
    }
}
