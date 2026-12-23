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

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * This codebase has an established failure pattern (reg-46/#49/reg-82 all independently hit the
 * same bug): a field added to the entity but not to {@code updateOfferFields}'s copy list silently
 * never persists after the initial create. Pins that {@code division}/{@code asrClauseApplicable}/
 * {@code asrReviewYear} (reg #92, contract document generation) are actually in that copy list.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OfferServiceUpdateFieldsTest {

    @Mock
    private OfferDataRepository offerRepository;

    @Mock
    private AuditLogService auditLogService;

    private OfferService service;

    @BeforeEach
    void setUp() {
        service = new OfferService();
        ReflectionTestUtils.setField(service, "offerRepository", offerRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);

        when(offerRepository.save(any(Offer.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("division, asrClauseApplicable and asrReviewYear round-trip through updateOffer()")
    void newContractFieldsPersistThroughUpdate() {
        Offer existing = new Offer();
        existing.setId("offer-1");
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(existing));

        Offer update = new Offer();
        update.setDivision("Group Risk Division");
        update.setAsrClauseApplicable(true);
        update.setAsrReviewYear(2027);

        Offer saved = service.updateOffer("offer-1", update, "recruiter-1");

        assertEquals("Group Risk Division", saved.getDivision());
        assertEquals(Boolean.TRUE, saved.getAsrClauseApplicable());
        assertEquals(2027, saved.getAsrReviewYear());
    }
}
