package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Offer;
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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ending an offer has to say why, whichever of the three endings it is.
 *
 * <p>Register #126. All three read their reason straight out of a {@code Map<String, String>} with
 * no validation at all, and the result is persisted — and for a rejection, emailed to the offer's
 * creator as the stated reason for the decision. Two separate screens were filling that field with
 * something nobody wrote: the approval panel sent the literal {@code 'Rejected'} on a bare click,
 * and the offers page allowed a blank submit because its reason box was wired to a state key it
 * never read back, so it looked broken and was never required.
 *
 * <p>These assert the refusal only. The happy paths are covered by the existing
 * {@code OfferService} tests, which already pass real reasons — the gap was never that a supplied
 * reason failed to store, it was that no reason was ever demanded.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OfferEndingReasonTest {

    @Mock private OfferDataRepository offerRepository;
    @Mock private AuditLogService auditLogService;

    private OfferService service;

    @BeforeEach
    void setUp() {
        service = new OfferService();
        ReflectionTestUtils.setField(service, "offerRepository", offerRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        when(offerRepository.save(any(Offer.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("Rejecting an offer with no reason is refused before the offer is even loaded")
    void rejectionRequiresAReason() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.rejectOffer("offer-1", null, "hr-1"));

        assertTrue(thrown.getMessage().contains("reason is required"), thrown.getMessage());
        verify(offerRepository, never()).save(any(Offer.class));
    }

    @Test
    @DisplayName("The literal the approval panel used to send is no longer accepted as an empty one")
    void blankRejectionIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> service.rejectOffer("offer-1", "", "hr-1"));
        assertThrows(IllegalArgumentException.class, () -> service.rejectOffer("offer-1", "  ", "hr-1"));
    }

    @Test
    @DisplayName("Withdrawing an offer with no reason is refused")
    void withdrawalRequiresAReason() {
        assertThrows(IllegalArgumentException.class, () ->
                service.withdrawOffer("offer-1", null, "hr-1"));
        assertThrows(IllegalArgumentException.class, () ->
                service.withdrawOffer("offer-1", "   ", "hr-1"));

        verify(offerRepository, never()).save(any(Offer.class));
    }

    @Test
    @DisplayName("Declining an offer with no reason is refused — including from the candidate portal")
    void declineRequiresAReason() {
        // The candidate-facing modal has always said "please provide a reason" and never required
        // one; this is the rule that makes that sentence true.
        assertThrows(IllegalArgumentException.class, () ->
                service.declineOffer("offer-1", null, "applicant-1"));
        assertThrows(IllegalArgumentException.class, () ->
                service.declineOffer("offer-1", "", "applicant-1"));

        verify(offerRepository, never()).save(any(Offer.class));
    }
}
