package com.arthmatic.shumelahire.service.email;

/**
 * Shared merge-field key names for the handful of fields that recur across the per-kind
 * {@code buildEmailMergeFields(...)} resolvers on {@code ApplicationService}, {@code
 * InterviewService} and friends (candidate/applicant name, job title, department appear in most
 * of the 22 {@code EmailTemplateKind} values). Without this, two resolvers in two different
 * services can drift on spelling — and because the merge step only substitutes a key it finds in
 * the field map, a spelling mismatch does not throw, it silently ships {@code {{candidateName}}}
 * in a real email.
 */
public final class EmailMergeFields {

    private EmailMergeFields() {
    }

    public static final String CANDIDATE_NAME = "candidateName";
    public static final String JOB_TITLE = "jobTitle";
    public static final String DEPARTMENT = "department";
    public static final String APPLICATION_ID = "applicationId";
    public static final String BASE_URL = "baseUrl";
}
