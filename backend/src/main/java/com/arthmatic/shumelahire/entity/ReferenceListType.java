package com.arthmatic.shumelahire.entity;

/**
 * The reference lists a tenant owns and may edit.
 *
 * <p>Register #139. The <em>set of lists</em> is a product decision, so it is an enum; the values
 * inside each list are tenant data, so they are rows. That split is the whole design: uThukela
 * grades on {@code B3/C1/C2/C3} while IDC's published scheme is {@code A/M/M1/P/S Band}, so a
 * compile-time enum of grades would put one tenant's scheme in the product's source and leave the
 * other unable to express its own.
 *
 * <p><b>What is deliberately not here.</b> The Employment Equity categories — race, gender,
 * disability — and the EEA occupational levels are fixed by the Employment Equity Act, identical
 * for every South African employer, and the EE report groups on their exact values. They stay
 * enums with no write path: a tenant that could edit them could silently break a statutory report,
 * and being unable to change them is the feature rather than a limitation.
 */
public enum ReferenceListType {

    /** IDC: A/M/M1/P/S Band. uThukela: B3/C1/C2/C3. Genuinely per-tenant. */
    JOB_GRADE("Job grade"),

    /**
     * Divisions and, through {@code parentId}, the sub-units beneath them.
     *
     * <p>Coexists with the {@code Department} entity rather than replacing it: {@code Department}
     * carries an HR-manager default and its own uniqueness index, which this does not. This list is
     * what constrains entry on the free-text {@code department} fields scattered across
     * Application, JobAd, JobPosting and Requisition.
     */
    DEPARTMENT("Department"),

    /**
     * Where a job is based — Sandton, Durban, Gqeberha, Bloemfontein.
     *
     * <p><b>Not interview venues.</b> {@code Interview.location} holds a boardroom, a Teams link or
     * a client site, written once for one meeting, and is deliberately left free text. IDC's
     * production data mixes the two today ("Cape Town" alongside "IDC Boardroom A, 19 Fredman
     * Drive, Sandton"), which is exactly why constraining every field named {@code location} would
     * have made it impossible to book an interview anywhere real.
     */
    WORK_LOCATION("Work location"),

    /**
     * IDC distinguishes six fixed-term durations (12/18/24/36/40/60 months) plus Permanent,
     * Graduate and Fixed Term Contractor — nine values where {@code EmploymentType} offers one
     * {@code CONTRACT}. The duration is what the fixed-term contract templates need.
     */
    CONTRACT_TYPE("Contract type"),

    /** IDC records External site / Internal site / Job Board; other tenants will differ. */
    SOURCING_CHANNEL("Sourcing channel");

    private final String displayName;

    ReferenceListType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** Whether this list accepts a parent, so a value can sit beneath another. */
    public boolean supportsHierarchy() {
        // Only departments nest today — IDC's structure is division → sub-unit. Grades and
        // locations are flat, and allowing a parent there would invite a hierarchy nobody reads.
        return this == DEPARTMENT;
    }
}
