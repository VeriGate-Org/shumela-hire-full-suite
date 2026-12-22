package com.arthmatic.shumelahire.entity;

/**
 * The real South African citizenship / right-to-work categories a recruiter needs distinguished —
 * register item #55. Deliberately separate from {@link Applicant#getCitizenshipStatus()}, which is
 * a voluntary, reporting-only Employment Equity field with no document attached and no bearing on
 * a recruitment decision; this field is mandatory at application time and, for every value other
 * than {@link #SOUTH_AFRICAN_CITIZEN}, requires a supporting document before the application can
 * be submitted.
 */
public enum RightToWorkStatus {
    SOUTH_AFRICAN_CITIZEN,
    /** Distinct from birthright citizenship because it is the category IDC's own incident was
     *  about — indistinguishable from {@link #SOUTH_AFRICAN_CITIZEN} under the old yes/no
     *  question, and the one that needed a document that question never asked for. */
    NATURALIZED_SA_CITIZEN,
    PERMANENT_RESIDENT,
    WORK_PERMIT_VISA_HOLDER,
    ASYLUM_SEEKER,
    FOREIGN_NATIONAL_OTHER
}
