package com.arthmatic.shumelahire.entity;

/**
 * Which candidate-facing consent form a {@link ConsentRequest} is for. Register item #57 —
 * all three used to be emailed to candidates outside ShumelaHire.
 */
public enum ConsentType {
    IDC_RECRUITMENT("IDC Recruitment Consent"),
    PSYCHOMETRIC_ASSESSMENT("Psychometric Assessment Consent"),
    DOTS_BACKGROUND_CHECK("DOTS Background Check Consent");

    private final String displayName;

    ConsentType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
