package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.service.ESignatureService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An offer reaches the candidate for signature only after somebody approved it. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ESignatureApprovalGuardTest {

    @Mock private ESignatureService eSignatureService;
    @Mock private OfferDataRepository offerRepository;
    @InjectMocks private ESignatureController controller;

    private int send(OfferStatus status) {
        Offer offer = new Offer();
        offer.setStatus(status);
        when(offerRepository.findById("o")).thenReturn(Optional.of(offer));
        when(eSignatureService.sendForSignature(any(), any(), any())).thenReturn("env");
        return controller.sendForSignature("o", Map.of("signerEmail", "a@example.com", "signerName", "A"))
                .getStatusCode().value();
    }

    @ParameterizedTest
    @EnumSource(names = {"APPROVED", "SENT", "AWAITING_SIGNATURE"})
    @DisplayName("An approved offer can be sent for signature")
    void approvedIsSent(OfferStatus status) {
        assertEquals(200, send(status));
    }

    @ParameterizedTest
    @EnumSource(names = {"APPROVED", "SENT", "AWAITING_SIGNATURE"}, mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Anything else is refused and nothing is sent")
    void unapprovedIsRefused(OfferStatus status) {
        assertEquals(400, send(status));
        verify(eSignatureService, never()).sendForSignature(any(), any(), any());
    }
}
