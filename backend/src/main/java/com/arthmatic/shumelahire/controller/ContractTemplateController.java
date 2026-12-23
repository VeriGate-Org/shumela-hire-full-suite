package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.ContractTemplate;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Admin CRUD for the contract clause library — IDC's own file-naming convention (two
 * near-identical permanent-contract files a few minutes apart, one labelled by an "effective
 * [date]") is evidence that this wording is revised periodically as a normal part of IDC's
 * process, now structured as versioned rows instead of dated filenames.
 *
 * <p>No in-app screen for editing clause text exists yet — this builds the backend only; seeding
 * is a one-time task done directly from the five source documents, not application code.
 */
@RestController
@RequestMapping("/api/contract-templates")
@PreAuthorize("hasRole('ADMIN')")
public class ContractTemplateController {

    @Autowired
    private ContractTemplateDataRepository contractTemplateRepository;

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
}
