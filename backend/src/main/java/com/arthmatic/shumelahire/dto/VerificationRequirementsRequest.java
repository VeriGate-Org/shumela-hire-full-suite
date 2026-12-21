package com.arthmatic.shumelahire.dto;

import java.util.List;

/**
 * The verification a requisition demands before a candidate may progress past Background Check.
 *
 * <p>Deliberately its own request rather than a slice of {@link JobPostingCreateRequest}: those
 * fields are settable only while a posting is a draft, because {@code JobPosting.canBeEdited()}
 * closes the whole record once it is approved — which is right for a title, a salary band or an
 * advertised description, and wrong for this. Verification requirements are a control on how the
 * vacancy is *run*, and the need to add one ("this role handles money — credit-check it") arrives
 * after approval far more often than before it.</p>
 */
public class VerificationRequirementsRequest {

    /** When true, the pipeline refuses to progress a candidate until every required check is CLEAR. */
    private Boolean enforceCheckCompletion;

    /** Check-type codes from the provider catalogue, e.g. CRIMINAL_CHECK, QUALIFICATION_VERIFICATION. */
    private List<String> requiredCheckTypes;

    /**
     * How many in-house {@code ReferenceCheck} records (register #82) must be {@code COMPLETED}
     * before a candidate may leave the {@code REFERENCE_CHECK} pipeline stage. Independent of
     * {@link #requiredCheckTypes}/{@link #enforceCheckCompletion} above — IDC does not use DOTS's
     * own {@code REFERENCE_CHECK} type at all, so this is not a variant of that control.
     * Set unconditionally on every call, same as {@link #requiredCheckTypes}/
     * {@link #enforceCheckCompletion} above — {@code null} resets the requisition back to "use
     * the default" (2) rather than leaving a previous explicit value in place. Validated 1–10
     * when present.
     */
    private Integer requiredReferenceCheckCount;

    /** Register #84 — same unconditional-set-on-every-call semantics as
     *  {@link #enforceCheckCompletion} (a plain boolean with a real default of {@code false}, not
     *  {@link #requiredReferenceCheckCount}'s "null resets to the default" nullable-Integer shape). */
    private Boolean enforcePsychometricCompletion;

    /** Register #84 — same semantics as {@link #enforcePsychometricCompletion}. A matched
     *  delinquent-register result blocks regardless of this flag; this only controls whether the
     *  check is required to have been run at all. */
    private Boolean enforceDelinquentCheckCompletion;

    public VerificationRequirementsRequest() {
    }

    public VerificationRequirementsRequest(Boolean enforceCheckCompletion, List<String> requiredCheckTypes) {
        this.enforceCheckCompletion = enforceCheckCompletion;
        this.requiredCheckTypes = requiredCheckTypes;
    }

    public Boolean getEnforceCheckCompletion() {
        return enforceCheckCompletion;
    }

    public void setEnforceCheckCompletion(Boolean enforceCheckCompletion) {
        this.enforceCheckCompletion = enforceCheckCompletion;
    }

    public List<String> getRequiredCheckTypes() {
        return requiredCheckTypes;
    }

    public void setRequiredCheckTypes(List<String> requiredCheckTypes) {
        this.requiredCheckTypes = requiredCheckTypes;
    }

    public Integer getRequiredReferenceCheckCount() {
        return requiredReferenceCheckCount;
    }

    public void setRequiredReferenceCheckCount(Integer requiredReferenceCheckCount) {
        this.requiredReferenceCheckCount = requiredReferenceCheckCount;
    }

    public Boolean getEnforcePsychometricCompletion() {
        return enforcePsychometricCompletion;
    }

    public void setEnforcePsychometricCompletion(Boolean enforcePsychometricCompletion) {
        this.enforcePsychometricCompletion = enforcePsychometricCompletion;
    }

    public Boolean getEnforceDelinquentCheckCompletion() {
        return enforceDelinquentCheckCompletion;
    }

    public void setEnforceDelinquentCheckCompletion(Boolean enforceDelinquentCheckCompletion) {
        this.enforceDelinquentCheckCompletion = enforceDelinquentCheckCompletion;
    }
}
