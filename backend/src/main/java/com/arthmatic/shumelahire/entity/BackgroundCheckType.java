package com.arthmatic.shumelahire.entity;

/**
 * The closed set of verification checks Dots Africa supports — register item #58.
 *
 * <p>Before this existed, {@code BackgroundCheckController.initiateCheck()} accepted any
 * non-empty list of strings as {@code checkTypes}: the 12 valid codes lived only as display data
 * inside {@code DotsAfricaService.CHECK_TYPES}, nothing validated an incoming request against
 * them. A typo or a stale client-side value would be stored and submitted to the provider
 * verbatim rather than rejected.</p>
 *
 * <p>Display name, description, turnaround and price stay where they are, in
 * {@code DotsAfricaService.CHECK_TYPES} — provider pricing can change independently of this enum,
 * and duplicating it here would be a second copy to keep in sync for no behavioural benefit.</p>
 *
 * <p>This is a prerequisite for a document-visibility policy per check type (e.g. "ID Verification
 * may only ever be given the candidate's ID, never their CV") — not that policy itself, which is
 * deliberately held until register #17 (the integration that would actually attach documents to a
 * check) is scoped. Writing "ID_VERIFICATION may only see ID documents" as code requires the check
 * type to be a known, closed value first.</p>
 */
public enum BackgroundCheckType {
    ID_VERIFICATION,
    CREDIT_CHECK,
    CRIMINAL_CHECK,
    FRAUD_CHECK,
    QUALIFICATION_VERIFICATION,
    REFERENCE_CHECK,
    EMPLOYMENT_HISTORY,
    PROFESSIONAL_BODY,
    SOCIAL_MEDIA_SCREENING,
    DIRECTORSHIP_CHECK,
    CITIZENSHIP_VERIFICATION,
    RESIDENCY_VERIFICATION
}
