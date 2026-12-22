package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One revision of the clause library for a {@link ContractDocumentKind} — one row per revision,
 * not per document kind, modeled on {@code JobProfile}'s header role (identity plus a pointer to
 * live content) but with the clause list embedded rather than a separate versioned child entity:
 * unlike {@code JobProfileVersion}, which is independently read by a picker UI, a
 * {@link ContractClause} list is never queried on its own — same rationale {@link OfferAmendment}
 * already documents for itself.
 *
 * <p>Exactly the versioning discipline IDC is already doing by hand with dated filenames
 * ("Permanent service contract (effective October 2026).docx"), now structured: activating a new
 * revision for a {@code documentKind} deactivates the prior one, same "one active row" discipline
 * {@code ReferenceCheckTemplate} uses.
 */
public class ContractTemplate extends TenantAwareEntity {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private String id;

    private ContractDocumentKind documentKind;

    private Integer versionNumber;

    private LocalDate effectiveFrom;

    private Boolean isActive = false;

    private List<ContractClause> clauses = new ArrayList<>();

    private String createdBy;

    private LocalDateTime createdAt;

    public ContractTemplate() {
        this.createdAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public ContractDocumentKind getDocumentKind() { return documentKind; }
    public void setDocumentKind(ContractDocumentKind documentKind) { this.documentKind = documentKind; }

    public Integer getVersionNumber() { return versionNumber; }
    public void setVersionNumber(Integer versionNumber) { this.versionNumber = versionNumber; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public List<ContractClause> getClauses() { return clauses; }
    public void setClauses(List<ContractClause> clauses) { this.clauses = clauses; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    /**
     * The fallback every tenant renders from until an admin creates and activates their own
     * revision via {@code ContractTemplateController} — same shape as
     * {@code ReferenceCheckTemplate.defaultQuestions()}: real extracted text, not a placeholder,
     * but a first pass pending IDC legal/HR sign-off on the exact wording (see the build plan's
     * Open Questions). Loaded from a classpath JSON resource rather than hardcoded as a Java
     * string literal, precisely so the next wording change is a file edit, not a redeploy of
     * application code — the same reasoning that put the clause library in the database at all
     * rather than a {@code switch}, just applied one step further back for the version nobody
     * has edited yet.
     */
    public static ContractTemplate defaultFor(ContractDocumentKind kind) {
        ContractTemplate template = new ContractTemplate();
        template.setDocumentKind(kind);
        template.setVersionNumber(0);
        template.setIsActive(true);
        template.setCreatedBy("system-default");
        template.setClauses(loadDefaultClauses(kind));
        return template;
    }

    private static List<ContractClause> loadDefaultClauses(ContractDocumentKind kind) {
        String resource = "/contract-templates/" + resourceFileFor(kind);
        try (InputStream in = ContractTemplate.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new UncheckedIOException(new IOException("Missing default contract template resource: " + resource));
            }
            return MAPPER.readValue(in, new TypeReference<List<ContractClause>>() {});
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load default contract template: " + resource, e);
        }
    }

    private static String resourceFileFor(ContractDocumentKind kind) {
        return switch (kind) {
            case FTC_CONTRACT -> "ftc-contract.json";
            case FTC_APPOINTMENT_LETTER -> "ftc-letter.json";
            case PERMANENT_CONTRACT -> "permanent-contract.json";
            case PERMANENT_APPOINTMENT_LETTER -> "permanent-letter.json";
        };
    }
}
