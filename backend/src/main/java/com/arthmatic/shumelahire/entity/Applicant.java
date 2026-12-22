package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class Applicant extends TenantAwareEntity {

    private String id;

    @NotBlank(message = "Name is required")
    private String name;

    @NotBlank(message = "Surname is required")
    private String surname;

    @NotBlank(message = "Email is required")
    @Email(message = "Valid email is required")
    private String email;

    private String phone;

    private String idPassportNumber;

    private String address;

    private String location;

    private String education;

    private String experience;

    private String skills;

    private String linkedinUrl;

    private String portfolioUrl;

    private String resumeUrl;

    private String coverLetter;

    private String source;

    private String userId;

    // Employment Equity demographic fields (optional, POPIA-compliant)
    private String gender;

    private String race;

    private String disabilityStatus;

    private String citizenshipStatus;

    // Captured by the public application form (the TalentLink-style apply page)
    private String alternativeEmail;

    private String homePhone;

    private String nationality;

    private String workPermitStatus;

    /** Register #55 — mandatory, application-level, document-backed; a genuinely separate concept
     *  from the voluntary EE {@link #citizenshipStatus} field above, which this must not touch. */
    private RightToWorkStatus rightToWorkStatus;

    private String disabilityDetails;

    private String highestQualification;

    private String qualificationName;

    private String currentJobTitle;

    private String yearsInCurrentRole;

    private Boolean demographicsConsent;

    private LocalDateTime demographicsConsentDate;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @JsonIgnore
    private List<Document> documents = new ArrayList<>();

    // Constructors
    public Applicant() {}

    public Applicant(String name, String surname, String email) {
        this.name = name;
        this.surname = surname;
        this.email = email;
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getSurname() { return surname; }
    public void setSurname(String surname) { this.surname = surname; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getIdPassportNumber() { return idPassportNumber; }
    public void setIdPassportNumber(String idPassportNumber) { this.idPassportNumber = idPassportNumber; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getEducation() { return education; }
    public void setEducation(String education) { this.education = education; }

    public String getExperience() { return experience; }
    public void setExperience(String experience) { this.experience = experience; }

    public String getSkills() { return skills; }
    public void setSkills(String skills) { this.skills = skills; }

    public String getLinkedinUrl() { return linkedinUrl; }
    public void setLinkedinUrl(String linkedinUrl) { this.linkedinUrl = linkedinUrl; }

    public String getPortfolioUrl() { return portfolioUrl; }
    public void setPortfolioUrl(String portfolioUrl) { this.portfolioUrl = portfolioUrl; }

    public String getResumeUrl() { return resumeUrl; }
    public void setResumeUrl(String resumeUrl) { this.resumeUrl = resumeUrl; }

    public String getCoverLetter() { return coverLetter; }
    public void setCoverLetter(String coverLetter) { this.coverLetter = coverLetter; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public String getRace() { return race; }
    public void setRace(String race) { this.race = race; }

    public String getDisabilityStatus() { return disabilityStatus; }
    public void setDisabilityStatus(String disabilityStatus) { this.disabilityStatus = disabilityStatus; }

    public String getCitizenshipStatus() { return citizenshipStatus; }
    public void setCitizenshipStatus(String citizenshipStatus) { this.citizenshipStatus = citizenshipStatus; }

    public Boolean getDemographicsConsent() { return demographicsConsent; }
    public void setDemographicsConsent(Boolean demographicsConsent) { this.demographicsConsent = demographicsConsent; }

    public LocalDateTime getDemographicsConsentDate() { return demographicsConsentDate; }
    public void setDemographicsConsentDate(LocalDateTime demographicsConsentDate) { this.demographicsConsentDate = demographicsConsentDate; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public List<Document> getDocuments() { return documents; }
    public void setDocuments(List<Document> documents) { this.documents = documents; }

    // Helper methods
    public String getFullName() {
        // Plain `name + " " + surname` concatenation stringifies a missing
        // half as the literal text "null" (Java's String + null behavior) —
        // e.g. an applicant with no surname on file displayed as "John
        // null", or as the bare "null null" the Edit Interview review step
        // showed for a candidate missing both. Kept always non-null (never
        // returning null itself) since ~50 call sites across the codebase
        // chain straight off this return value (e.g. .toLowerCase()) with
        // no null check of their own.
        String first = name != null ? name.trim() : "";
        String last = surname != null ? surname.trim() : "";
        return (first + " " + last).trim();
    }

    public void setFullName(String fullName) {
        if (fullName != null && fullName.contains(" ")) {
            int idx = fullName.indexOf(' ');
            this.name = fullName.substring(0, idx);
            this.surname = fullName.substring(idx + 1);
        } else {
            this.name = fullName;
            this.surname = "";
        }
    }

    @Override
    public String toString() {
        return "Applicant{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", surname='" + surname + '\'' +
                ", email='" + email + '\'' +
                '}';
    }

    // Public application form fields
    public String getAlternativeEmail() { return alternativeEmail; }
    public void setAlternativeEmail(String alternativeEmail) { this.alternativeEmail = alternativeEmail; }
    public String getHomePhone() { return homePhone; }
    public void setHomePhone(String homePhone) { this.homePhone = homePhone; }
    public String getNationality() { return nationality; }
    public void setNationality(String nationality) { this.nationality = nationality; }
    public String getWorkPermitStatus() { return workPermitStatus; }
    public void setWorkPermitStatus(String workPermitStatus) { this.workPermitStatus = workPermitStatus; }
    public RightToWorkStatus getRightToWorkStatus() { return rightToWorkStatus; }
    public void setRightToWorkStatus(RightToWorkStatus rightToWorkStatus) { this.rightToWorkStatus = rightToWorkStatus; }
    public String getDisabilityDetails() { return disabilityDetails; }
    public void setDisabilityDetails(String disabilityDetails) { this.disabilityDetails = disabilityDetails; }
    public String getHighestQualification() { return highestQualification; }
    public void setHighestQualification(String highestQualification) { this.highestQualification = highestQualification; }
    public String getQualificationName() { return qualificationName; }
    public void setQualificationName(String qualificationName) { this.qualificationName = qualificationName; }
    public String getCurrentJobTitle() { return currentJobTitle; }
    public void setCurrentJobTitle(String currentJobTitle) { this.currentJobTitle = currentJobTitle; }
    public String getYearsInCurrentRole() { return yearsInCurrentRole; }
    public void setYearsInCurrentRole(String yearsInCurrentRole) { this.yearsInCurrentRole = yearsInCurrentRole; }
}
