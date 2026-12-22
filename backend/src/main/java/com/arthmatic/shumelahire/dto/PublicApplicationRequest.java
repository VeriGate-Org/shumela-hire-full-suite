package com.arthmatic.shumelahire.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The public application form: what a candidate fills in to apply for an advertised role without
 * creating an account. The fields mirror the TalentLink apply form IDC used before ShumelaHire —
 * personal information, statutory Employment Equity questions, a short questionnaire, the CV and
 * the data privacy statement. The CV travels as its own multipart part, not in here.
 */
public class PublicApplicationRequest {

    /** The posting (or advert) id the apply link carries as {@code jobId}. */
    @NotBlank(message = "The job you are applying for is missing")
    @Size(max = 100)
    private String jobId;

    // ── Personal information ────────────────────────────────────────────────

    @NotBlank(message = "First name is required")
    @Size(max = 100, message = "First name must not exceed 100 characters")
    private String firstName;

    @NotBlank(message = "Last name is required")
    @Size(max = 100, message = "Last name must not exceed 100 characters")
    private String lastName;

    @NotBlank(message = "Email address is required")
    @Email(message = "Please use email format: name@example.com")
    @Size(max = 254)
    private String email;

    @Email(message = "Alternative email: please use email format name@example.com")
    @Size(max = 254)
    private String alternativeEmail;

    @NotBlank(message = "Mobile phone number is required")
    @Pattern(regexp = "^\\+?[0-9 ()-]{6,25}$", message = "Mobile phone number is not valid")
    private String mobilePhone;

    @Pattern(regexp = "^$|^\\+?[0-9 ()-]{6,25}$", message = "Home phone number is not valid")
    private String homePhone;

    /** "Are you a South African citizen or do you have Permanent Residency?" — Yes / No. */
    @NotBlank(message = "Tell us whether you are a South African citizen or permanent resident")
    @Pattern(regexp = "Yes|No", message = "Citizenship answer must be Yes or No")
    private String saCitizenOrPermanentResident;

    /** Asked only when the answer above is No — Yes / No. */
    @Pattern(regexp = "^$|Yes|No", message = "Work permit answer must be Yes or No")
    private String workPermit;

    /**
     * A {@code RightToWorkStatus} enum name — register #55. Separate from, and more specific than,
     * {@link #saCitizenOrPermanentResident}/{@link #workPermit} above: those feed the voluntary EE
     * {@code citizenshipStatus} field and stop at a yes/no, which is exactly why a naturalised
     * citizen could never be told apart from a birthright one. Mandatory, and — for every value
     * other than {@code SOUTH_AFRICAN_CITIZEN} — paired with a required supporting document.
     */
    @NotBlank(message = "Tell us your citizenship / right-to-work status")
    @Pattern(
            regexp = "SOUTH_AFRICAN_CITIZEN|NATURALIZED_SA_CITIZEN|PERMANENT_RESIDENT|WORK_PERMIT_VISA_HOLDER|ASYLUM_SEEKER|FOREIGN_NATIONAL_OTHER",
            message = "Citizenship / right-to-work status is not a recognised value")
    private String rightToWorkStatus;

    @NotBlank(message = "ID / Passport number is required")
    @Size(max = 30, message = "ID / Passport number must not exceed 30 characters")
    private String idPassportNumber;

    // ── Statutory information (Department of Employment and Labour) ─────────

    @NotBlank(message = "Ethnicity is required")
    @Size(max = 50)
    private String ethnicity;

    @NotBlank(message = "Gender is required")
    @Size(max = 50)
    private String gender;

    @NotBlank(message = "Tell us whether you have a disability")
    @Pattern(regexp = "Yes|No", message = "Disability answer must be Yes or No")
    private String disability;

    @Size(max = 500, message = "Disability details must not exceed 500 characters")
    private String disabilityDetails;

    @NotBlank(message = "Nationality is required")
    @Size(max = 100)
    private String nationality;

    // ── Questionnaire ───────────────────────────────────────────────────────

    @NotBlank(message = "Qualification completed is required")
    @Size(max = 100)
    private String highestQualification;

    @Size(max = 200, message = "Qualification name must not exceed 200 characters")
    private String qualificationName;

    @Size(max = 150, message = "Current job title must not exceed 150 characters")
    private String currentJobTitle;

    @NotBlank(message = "Total years in current job title is required")
    @Size(max = 50)
    private String yearsInCurrentRole;

    /** Optional — not every candidate will fill it in, and this must never block submission. */
    @Size(max = 30, message = "No more than 30 skills")
    private java.util.List<@Size(max = 100) String> skills;

    @NotBlank(message = "Tell us how you heard about us")
    @Size(max = 100)
    private String referralSource;

    // ── Data privacy statement ──────────────────────────────────────────────

    private boolean privacyConsent;

    @AssertTrue(message = "You must agree to the Data Privacy Statement to apply")
    public boolean isPrivacyConsentGiven() {
        return privacyConsent;
    }

    @AssertTrue(message = "Tell us whether you have a work permit or are eligible to work in South Africa")
    public boolean isWorkPermitAnsweredWhenNeeded() {
        return !"No".equals(saCitizenOrPermanentResident) || (workPermit != null && !workPermit.isBlank());
    }

    @AssertTrue(message = "Please specify the nature of your disability")
    public boolean isDisabilityDetailedWhenDisclosed() {
        return !"Yes".equals(disability) || (disabilityDetails != null && !disabilityDetails.isBlank());
    }

    // ── Getters and setters ─────────────────────────────────────────────────

    public String getJobId() { return jobId; }
    public void setJobId(String jobId) { this.jobId = jobId; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAlternativeEmail() { return alternativeEmail; }
    public void setAlternativeEmail(String alternativeEmail) { this.alternativeEmail = alternativeEmail; }
    public String getMobilePhone() { return mobilePhone; }
    public void setMobilePhone(String mobilePhone) { this.mobilePhone = mobilePhone; }
    public String getHomePhone() { return homePhone; }
    public void setHomePhone(String homePhone) { this.homePhone = homePhone; }
    public String getSaCitizenOrPermanentResident() { return saCitizenOrPermanentResident; }
    public void setSaCitizenOrPermanentResident(String v) { this.saCitizenOrPermanentResident = v; }
    public String getWorkPermit() { return workPermit; }
    public void setWorkPermit(String workPermit) { this.workPermit = workPermit; }
    public String getRightToWorkStatus() { return rightToWorkStatus; }
    public void setRightToWorkStatus(String rightToWorkStatus) { this.rightToWorkStatus = rightToWorkStatus; }
    public String getIdPassportNumber() { return idPassportNumber; }
    public void setIdPassportNumber(String idPassportNumber) { this.idPassportNumber = idPassportNumber; }
    public String getEthnicity() { return ethnicity; }
    public void setEthnicity(String ethnicity) { this.ethnicity = ethnicity; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public String getDisability() { return disability; }
    public void setDisability(String disability) { this.disability = disability; }
    public String getDisabilityDetails() { return disabilityDetails; }
    public void setDisabilityDetails(String disabilityDetails) { this.disabilityDetails = disabilityDetails; }
    public String getNationality() { return nationality; }
    public void setNationality(String nationality) { this.nationality = nationality; }
    public String getHighestQualification() { return highestQualification; }
    public void setHighestQualification(String highestQualification) { this.highestQualification = highestQualification; }
    public String getQualificationName() { return qualificationName; }
    public void setQualificationName(String qualificationName) { this.qualificationName = qualificationName; }
    public String getCurrentJobTitle() { return currentJobTitle; }
    public void setCurrentJobTitle(String currentJobTitle) { this.currentJobTitle = currentJobTitle; }
    public String getYearsInCurrentRole() { return yearsInCurrentRole; }
    public void setYearsInCurrentRole(String yearsInCurrentRole) { this.yearsInCurrentRole = yearsInCurrentRole; }

    public java.util.List<String> getSkills() { return skills; }
    public void setSkills(java.util.List<String> skills) { this.skills = skills; }
    public String getReferralSource() { return referralSource; }
    public void setReferralSource(String referralSource) { this.referralSource = referralSource; }
    public boolean isPrivacyConsent() { return privacyConsent; }
    public void setPrivacyConsent(boolean privacyConsent) { this.privacyConsent = privacyConsent; }
}
