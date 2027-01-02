package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.ContractClause;
import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.ContractTemplate;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Admin CRUD for the contract clause library — IDC's own file-naming convention (two
 * near-identical permanent-contract files a few minutes apart, one labelled by an "effective
 * [date]") is evidence that this wording is revised periodically as a normal part of IDC's
 * process, now structured as versioned rows instead of dated filenames.
 *
 * <p>Widened to {@code ADMIN} and {@code HR_MANAGER} (was {@code ADMIN}-only) — the same
 * day-to-day-ownership call register #141 made for email copy applies here too.
 */
@RestController
@RequestMapping("/api/contract-templates")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
public class ContractTemplateController {

    @Autowired
    private ContractTemplateDataRepository contractTemplateRepository;

    @Autowired
    private OfferDataRepository offerRepository;

    @Autowired
    private ContractDocumentService contractDocumentService;

    @PostMapping
    public ResponseEntity<ContractTemplate> create(@RequestBody ContractTemplate template) {
        template.setId(null);
        template.setIsActive(false);
        if (template.getVersionNumber() == null) {
            int nextVersion = contractTemplateRepository.findByDocumentKind(template.getDocumentKind()).stream()
                    .map(ContractTemplate::getVersionNumber)
                    .filter(Objects::nonNull)
                    .max(Integer::compareTo)
                    .orElse(0) + 1;
            template.setVersionNumber(nextVersion);
        }
        return ResponseEntity.ok(contractTemplateRepository.save(template));
    }

    @GetMapping
    public ResponseEntity<List<ContractTemplate>> list(@RequestParam ContractDocumentKind documentKind) {
        return ResponseEntity.ok(contractTemplateRepository.findByDocumentKind(documentKind));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable String id) {
        return contractTemplateRepository.findById(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Activates this revision and deactivates the prior active revision for the same
     *  {@code documentKind} — the same one-active-row discipline {@code ReferenceCheckTemplate}
     *  uses, just per document kind rather than per tenant. */
    @PostMapping("/{id}/activate")
    public ResponseEntity<?> activate(@PathVariable String id) {
        ContractTemplate target = contractTemplateRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Contract template not found: " + id));

        for (ContractTemplate existing : contractTemplateRepository.findByDocumentKind(target.getDocumentKind())) {
            if (Boolean.TRUE.equals(existing.getIsActive()) && !existing.getId().equals(target.getId())) {
                existing.setIsActive(false);
                contractTemplateRepository.save(existing);
            }
        }

        target.setIsActive(true);
        return ResponseEntity.ok(contractTemplateRepository.save(target));
    }

    /**
     * Renders a real offer's PDF with this (possibly unsaved) draft's clauses substituted for
     * whichever document kind they belong to — every other input (merge fields, annexure,
     * signatory) still resolves from the real {@code offerId} exactly as a real send would, per
     * {@link ContractDocumentService}'s own "preview and send must never drift into two code
     * paths" invariant. The editor's Preview button needs this: the existing
     * {@code GET /api/offers/{offerId}/document/preview} only ever renders whichever revision is
     * currently active, with no way to substitute an in-progress edit.
     */
    @PostMapping("/preview")
    public ResponseEntity<?> preview(@RequestBody PreviewRequest request) {
        Offer offer = offerRepository.findById(request.getOfferId())
                .orElseThrow(() -> new RuntimeException("Offer not found: " + request.getOfferId()));
        try {
            byte[] pdf = contractDocumentService.previewDraft(offer, request.getDocumentKind(), request.getClauses());
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentDispositionFormData("inline", "contract-template-preview.pdf");
            return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
        } catch (IllegalStateException e) {
            // No template exists for this offer's OfferType — a real gap to surface, not a 500.
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to render preview"));
        }
    }

    public static class PreviewRequest {
        private ContractDocumentKind documentKind;
        private List<ContractClause> clauses;
        private String offerId;

        public ContractDocumentKind getDocumentKind() { return documentKind; }
        public void setDocumentKind(ContractDocumentKind documentKind) { this.documentKind = documentKind; }

        public List<ContractClause> getClauses() { return clauses; }
        public void setClauses(List<ContractClause> clauses) { this.clauses = clauses; }

        public String getOfferId() { return offerId; }
        public void setOfferId(String offerId) { this.offerId = offerId; }
    }
}
