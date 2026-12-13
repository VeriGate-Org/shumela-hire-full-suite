package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferAmendment;
import com.arthmatic.shumelahire.entity.OfferStatus;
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
 * Before {@code Offer.amend()} existed, {@code OfferStatus.canBeEdited()} meant there was no path
 * at all — logged or otherwise — to change an offer once it had moved past {@code DRAFT}/{@code
 * UNDER_NEGOTIATION}. These cases pin that the new path is narrow (refuses exactly the statuses
 * that already have a normal edit route) and that every amendment is recorded, not just applied.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OfferAmendmentTest {

    @Mock
    private OfferDataRepository offerRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private NotificationService notificationService;

    private OfferService service;

    @BeforeEach
    void setUp() {
        service = new OfferService();
        ReflectionTestUtils.setField(service, "offerRepository", offerRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);

        when(offerRepository.save(any(Offer.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Offer offer(OfferStatus status) {
        Offer offer = new Offer();
        offer.setId("offer-1");
        offer.setOfferNumber("OFF-2026-099");
        offer.setStatus(status);
        return offer;
    }

    @Test
    @DisplayName("an APPROVED offer, with no other edit path, can be amended and the amendment is recorded")
    void amendsAnApprovedOffer() {
        Offer approved = offer(OfferStatus.APPROVED);
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(approved));

        Offer result = service.amend("offer-1", "base salary", "750000", "780000",
                "Below-band correction identified during IDC appointment pack review", "user-1", "Arthur");

        assertEquals(1, result.getAmendmentHistory().size());
        OfferAmendment amendment = result.getAmendmentHistory().get(0);
        assertEquals("base salary", amendment.getFieldChanged());
        assertEquals("750000", amendment.getBefore());
        assertEquals("780000", amendment.getAfter());
        assertEquals("user-1", amendment.getAmendedByUserId());
        assertEquals("Arthur", amendment.getAmendedByName());
        assertNotNull(amendment.getTimestamp());

        verify(offerRepository).save(approved);
        verify(auditLogService).logUserAction(eq("user-1"), eq("OFFER_AMENDED"), eq("Offer"), eq("offer-1"), anyString());
    }

    @Test
    @DisplayName("a DRAFT offer is refused — the normal edit endpoint already covers it")
    void refusesADraftOffer() {
        Offer draft = offer(OfferStatus.DRAFT);
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(draft));

        assertThrows(RuntimeException.class, () ->
                service.amend("offer-1", "base salary", "750000", "780000", "reason", "user-1", "Arthur"));

        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("an UNDER_NEGOTIATION offer is refused for the same reason as DRAFT")
    void refusesAnUnderNegotiationOffer() {
        Offer negotiating = offer(OfferStatus.UNDER_NEGOTIATION);
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(negotiating));

        assertThrows(RuntimeException.class, () ->
                service.amend("offer-1", "start date", "2027-01-01", "2027-02-01", "reason", "user-1", "Arthur"));

        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("a second amendment to an already-amended offer appends rather than overwrites")
    void secondAmendmentAppends() {
        Offer offer = offer(OfferStatus.SIGNED);
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(offer));

        service.amend("offer-1", "base salary", "750000", "780000", "first reason", "user-1", "Arthur");
        Offer result = service.amend("offer-1", "start date", "2027-01-01", "2027-02-01", "second reason", "user-2", "Thandi");

        assertEquals(2, result.getAmendmentHistory().size());
        assertEquals("base salary", result.getAmendmentHistory().get(0).getFieldChanged());
        assertEquals("start date", result.getAmendmentHistory().get(1).getFieldChanged());
    }
}
