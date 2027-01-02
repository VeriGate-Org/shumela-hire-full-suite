package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.ContractClause;
import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.ContractTemplate;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.service.ContractDocumentService;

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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Activating a new revision must deactivate the prior one for the same document kind — the same
 * "one active row" discipline {@code ReferenceCheckTemplate} uses, just per kind instead of per
 * tenant. A missed deactivation here means two "active" templates exist at once and
 * {@code findActiveByDocumentKind} silently picks whichever one the GSI happens to return first.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractTemplateControllerTest {

    @Mock
    private ContractTemplateDataRepository contractTemplateRepository;

    @Mock
    private OfferDataRepository offerRepository;

    @Mock
    private ContractDocumentService contractDocumentService;

    @InjectMocks
    private ContractTemplateController controller;

    private ContractTemplate template(String id, int version, boolean active) {
        ContractTemplate template = new ContractTemplate();
        template.setId(id);
        template.setDocumentKind(ContractDocumentKind.PERMANENT_CONTRACT);
        template.setVersionNumber(version);
        template.setIsActive(active);
        return template;
    }

    @BeforeEach
    void setUp() {
        when(contractTemplateRepository.save(any(ContractTemplate.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("activating a new revision deactivates the prior active revision for the same kind")
    void activatingDeactivatesThePriorRevision() {
        ContractTemplate oldActive = template("old-1", 1, true);
        ContractTemplate newRevision = template("new-1", 2, false);

        when(contractTemplateRepository.findById("new-1")).thenReturn(java.util.Optional.of(newRevision));
        when(contractTemplateRepository.findByDocumentKind(ContractDocumentKind.PERMANENT_CONTRACT))
                .thenReturn(List.of(oldActive, newRevision));

        controller.activate("new-1");

        ArgumentCaptor<ContractTemplate> saved = ArgumentCaptor.forClass(ContractTemplate.class);
        verify(contractTemplateRepository, org.mockito.Mockito.times(2)).save(saved.capture());

        ContractTemplate deactivated = saved.getAllValues().get(0);
        ContractTemplate activated = saved.getAllValues().get(1);
        assertEquals("old-1", deactivated.getId());
        assertFalse(deactivated.getIsActive());
        assertEquals("new-1", activated.getId());
        assertEquals(Boolean.TRUE, activated.getIsActive());
    }

    @Test
    @DisplayName("a brand-new template is created inactive, with the next version number auto-assigned")
    void createAssignsNextVersionAndStaysInactive() {
        when(contractTemplateRepository.findByDocumentKind(ContractDocumentKind.PERMANENT_CONTRACT))
                .thenReturn(List.of(template("v1", 1, true), template("v2", 2, false)));

        ContractTemplate request = new ContractTemplate();
        request.setDocumentKind(ContractDocumentKind.PERMANENT_CONTRACT);

        ResponseEntity<ContractTemplate> response = controller.create(request);

        assertEquals(3, response.getBody().getVersionNumber());
        assertFalse(response.getBody().getIsActive());
    }

    @Test
    @DisplayName("preview renders the draft's clauses against the real offer and returns PDF bytes")
    void previewRendersDraftAgainstRealOffer() throws Exception {
        Offer offer = new Offer();
        offer.setId("offer-1");
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(offer));

        ContractClause clause = new ContractClause();
        clause.setClauseNumber("1");
        clause.setBodyTemplate("Draft wording.");
        byte[] pdfBytes = new byte[] {1, 2, 3};
        when(contractDocumentService.previewDraft(eq(offer), eq(ContractDocumentKind.PERMANENT_CONTRACT), any()))
                .thenReturn(pdfBytes);

        ContractTemplateController.PreviewRequest request = new ContractTemplateController.PreviewRequest();
        request.setOfferId("offer-1");
        request.setDocumentKind(ContractDocumentKind.PERMANENT_CONTRACT);
        request.setClauses(List.of(clause));

        ResponseEntity<?> response = controller.preview(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(pdfBytes, (byte[]) response.getBody());
    }

    @Test
    @DisplayName("preview surfaces an unsupported offer type as a 400, not a 500")
    void previewSurfacesUnsupportedOfferTypeAsBadRequest() throws Exception {
        Offer offer = new Offer();
        offer.setId("offer-1");
        when(offerRepository.findById("offer-1")).thenReturn(Optional.of(offer));
        when(contractDocumentService.previewDraft(any(), any(), any()))
                .thenThrow(new IllegalStateException(
                        "No contract document template exists for offer type CONSULTANT"));

        ContractTemplateController.PreviewRequest request = new ContractTemplateController.PreviewRequest();
        request.setOfferId("offer-1");
        request.setDocumentKind(ContractDocumentKind.PERMANENT_CONTRACT);
        request.setClauses(List.of());

        ResponseEntity<?> response = controller.preview(request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertTrue(((java.util.Map<?, ?>) response.getBody()).get("error").toString().contains("CONSULTANT"));
    }
}
