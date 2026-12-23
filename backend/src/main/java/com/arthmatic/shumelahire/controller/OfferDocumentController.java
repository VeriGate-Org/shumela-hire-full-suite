package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.service.ContractDocumentService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

/**
 * Lets staff see the actual merged offer document before {@code sendForSignature} fires — a
 * preview step that didn't exist at all until this register item: {@code OfferManagement.tsx}'s
 * e-sign modal previously went straight from the modal to the send call with no document shown.
 */
@RestController
@RequestMapping("/api/offers")
public class OfferDocumentController {

    @Autowired
    private OfferDataRepository offerRepository;

    @Autowired
    private ContractDocumentService contractDocumentService;

    @GetMapping("/{offerId}/document/preview")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> previewDocument(@PathVariable String offerId) {
        Offer offer = offerRepository.findById(offerId)
                .orElseThrow(() -> new RuntimeException("Offer not found: " + offerId));

        try {
            byte[] pdf = contractDocumentService.previewOfferPackage(offer);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentDispositionFormData("inline", "offer-preview-" + offer.getOfferNumber() + ".pdf");
            return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
        } catch (IllegalStateException e) {
            // No template exists for this offer's OfferType (e.g. CONSULTANT, INTERNSHIP) — a
            // real gap to surface to the user, not a server error to hide.
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to render offer document"));
        }
    }
}
