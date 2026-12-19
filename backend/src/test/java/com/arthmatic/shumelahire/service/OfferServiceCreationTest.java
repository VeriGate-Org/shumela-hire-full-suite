package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;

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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The old check ({@code canCreateOfferForApplication}, keyed on the coarser
 * {@code ApplicationStatus}) is replaced with a {@link PipelineStage} range — closing a subtle
 * hole where {@code StatusStageAlignment} collapses both Reference Check and Background Check
 * pipeline stages onto one {@code ApplicationStatus.REFERENCE_CHECK}, meaning an offer could be
 * creatable before background checks had actually cleared.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OfferServiceCreationTest {

    @Mock private OfferDataRepository offerRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;

    private OfferService service;
    private Application application;

    @BeforeEach
    void setUp() {
        service = new OfferService();
        ReflectionTestUtils.setField(service, "offerRepository", offerRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);

        application = new Application();
        application.setId("app-1");
        application.setPipelineStage(PipelineStage.BACKGROUND_CHECK);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
    }

    @Test
    @DisplayName("Creating an offer consults the guard with the Reference-Check-to-Offer-Negotiation range")
    void consultsGuardWithExpectedRange() {
        when(offerRepository.save(any(Offer.class))).thenAnswer(inv -> inv.getArgument(0));

        Offer offer = new Offer();
        offer.setBaseSalary(new java.math.BigDecimal("30000"));
        service.createOffer("app-1", offer, "hr-1");

        verify(applicationLifecycleGuard).requireStageWithin(
                application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION, "create an offer");
    }

    @Test
    @DisplayName("A guard refusal (e.g. background checks still outstanding) blocks offer creation outright")
    void guardRefusalBlocksCreation() {
        doThrow(new IllegalStateException("Cannot create an offer while the application is at Background Check."))
                .when(applicationLifecycleGuard)
                .requireStageWithin(any(), any(), any(), anyString());

        assertThrows(IllegalStateException.class, () -> service.createOffer("app-1", new Offer(), "hr-1"));

        verify(offerRepository, never()).save(any(Offer.class));
    }
}
