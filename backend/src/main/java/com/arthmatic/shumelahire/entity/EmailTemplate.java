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
 * One revision of the clause library for an {@link EmailTemplateKind} — one row per revision, not
 * per kind, the same shape {@link ContractTemplate} uses for contracts: activating a new revision
 * for a kind deactivates the prior one, same "one active row" discipline.
 *
 * <p>Unlike {@code ContractTemplate}, every tenant is expected to have its own active row per kind
 * from day one — seeded explicitly (see {@code EmailTemplateSeederService}), not discovered lazily
 * via {@link #defaultFor}. {@link #defaultFor} still exists here as the same defensive fallback
 * {@code ContractTemplate.defaultFor} is for contracts — "disappear quietly, not 500 a send" if a
 * tenant somehow has no active row — not the primary way content reaches a tenant.
 */
public class EmailTemplate extends TenantAwareEntity {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private String id;

    private EmailTemplateKind kind;

    private Integer versionNumber;

    private LocalDate effectiveFrom;

    private Boolean isActive = false;

    private List<EmailClause> clauses = new ArrayList<>();

    private String createdBy;

    private LocalDateTime createdAt;

    public EmailTemplate() {
        this.createdAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public EmailTemplateKind getKind() { return kind; }
    public void setKind(EmailTemplateKind kind) { this.kind = kind; }

    public Integer getVersionNumber() { return versionNumber; }
    public void setVersionNumber(Integer versionNumber) { this.versionNumber = versionNumber; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public List<EmailClause> getClauses() { return clauses; }
    public void setClauses(List<EmailClause> clauses) { this.clauses = clauses; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    /**
     * The fallback a tenant renders from if it somehow has no active row for this kind — real
     * extracted copy, not a placeholder, transcribed verbatim from the Java literals this feature
     * replaces. Loaded from a classpath JSON resource, same reasoning as
     * {@code ContractTemplate.defaultFor}: the next wording change is a file edit, not a redeploy,
     * for the one revision nobody has edited yet.
     */
    public static EmailTemplate defaultFor(EmailTemplateKind kind) {
        EmailTemplate template = new EmailTemplate();
        template.setKind(kind);
        template.setVersionNumber(0);
        template.setIsActive(true);
        template.setCreatedBy("system-default");
        template.setClauses(loadDefaultClauses(kind));
        return template;
    }

    private static List<EmailClause> loadDefaultClauses(EmailTemplateKind kind) {
        String resource = "/email-templates/" + resourceFileFor(kind);
        try (InputStream in = EmailTemplate.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new UncheckedIOException(new IOException("Missing default email template resource: " + resource));
            }
            return MAPPER.readValue(in, new TypeReference<List<EmailClause>>() {});
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load default email template: " + resource, e);
        }
    }

    private static String resourceFileFor(EmailTemplateKind kind) {
        return kind.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-') + ".json";
    }
}
