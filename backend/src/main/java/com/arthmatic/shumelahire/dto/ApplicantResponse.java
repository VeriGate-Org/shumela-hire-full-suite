package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.Applicant;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

public class ApplicantResponse {
    
    private String id;
    private String name;
    private String surname;
    private String email;
    private String phone;
    private String idPassportNumber;
    private String address;
    private String education;
    private String experience;
    private String skills;
    private String gender;
    private String race;
    private String disabilityStatus;
    private String citizenshipStatus;
    private String alternativeEmail;
    private String homePhone;
    private String nationality;
    private String workPermitStatus;
    private String disabilityDetails;
    private String highestQualification;
    private String qualificationName;
    private String currentJobTitle;
    private String yearsInCurrentRole;
    private Boolean demographicsConsent;

    /**
     * Whether the demographic fields above were withheld from this response.
     *
     * <p>Sent so a caller can tell <b>withheld</b> from <b>never captured</b>. Without it a
     * redacted record is indistinguishable from an applicant who declined to answer, and a report
     * built on the difference would be wrong in a way nobody could see.
     */
    private boolean demographicsRedacted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<DocumentResponse> documents;
    
    // Constructors
    public ApplicantResponse() {}
    
    /**
     * Build a response with demographic fields withheld.
     *
     * <p><b>Redaction is the default on purpose.</b> Race, gender, disability and citizenship were
     * returned in the clear from {@code GET /api/applicants}, which is authorised for RECRUITER,
     * HIRING_MANAGER, APPLICANT and EMPLOYEE as well as HR — so any signed-in employee, and any
     * signed-in candidate, could page every applicant's demographics. The same DTO masked the ID
     * number, so the sensitivity of the record was understood; these four fields were simply
     * missed.
     *
     * <p>Defaulting to redacted means a call site that forgets to say who is asking withholds
     * rather than leaks. Disclosure is the deliberate act.
     */
    public ApplicantResponse(Applicant applicant) {
        this(applicant, false);
    }

    /**
     * @param discloseDemographics whether this viewer may see the demographic fields —
     *                             see {@code DemographicsAccess}, which decides it
     */
    public ApplicantResponse(Applicant applicant, boolean discloseDemographics) {
        this.id = applicant.getId();
        this.name = applicant.getName();
        this.surname = applicant.getSurname();
        this.email = applicant.getEmail();
        this.phone = applicant.getPhone();
        this.idPassportNumber = maskIdNumber(applicant.getIdPassportNumber());
        this.address = applicant.getAddress();
        this.education = applicant.getEducation();
        this.experience = applicant.getExperience();
        this.skills = applicant.getSkills();
        // The consent flag itself is not sensitive and is always sent: HR needs to know whether
        // an applicant answered, and that is a different question from what they answered.
        this.demographicsConsent = applicant.getDemographicsConsent();
        this.demographicsRedacted = !discloseDemographics;
        if (discloseDemographics) {
            this.gender = applicant.getGender();
            this.race = applicant.getRace();
            this.disabilityStatus = applicant.getDisabilityStatus();
            this.citizenshipStatus = applicant.getCitizenshipStatus();
            this.alternativeEmail = applicant.getAlternativeEmail();
            this.homePhone = applicant.getHomePhone();
            this.nationality = applicant.getNationality();
            this.workPermitStatus = applicant.getWorkPermitStatus();
            this.disabilityDetails = applicant.getDisabilityDetails();
            this.highestQualification = applicant.getHighestQualification();
            this.qualificationName = applicant.getQualificationName();
            this.currentJobTitle = applicant.getCurrentJobTitle();
            this.yearsInCurrentRole = applicant.getYearsInCurrentRole();
        }
        this.createdAt = applicant.getCreatedAt();
        this.updatedAt = applicant.getUpdatedAt();
        
        if (applicant.getDocuments() != null) {
            this.documents = applicant.getDocuments().stream()
                    .map(DocumentResponse::new)
                    .collect(Collectors.toList());
        }
    }
    
    // Static factory method
    public static ApplicantResponse fromEntity(Applicant applicant) {
        return new ApplicantResponse(applicant, false);
    }

    /** Build a response deciding disclosure explicitly. */
    public static ApplicantResponse fromEntity(Applicant applicant, boolean discloseDemographics) {
        return new ApplicantResponse(applicant, discloseDemographics);
    }
    
    // Getters and Setters
    public String getId() {
        return id;
    }
    
    public void setId(String id) {
        this.id = id;
    }
    
    public String getName() {
        return name;
    }
    
    public void setName(String name) {
        this.name = name;
    }
    
    public String getSurname() {
        return surname;
    }
    
    public void setSurname(String surname) {
        this.surname = surname;
    }
    
    public String getEmail() {
        return email;
    }
    
    public void setEmail(String email) {
        this.email = email;
    }
    
    public String getPhone() {
        return phone;
    }
    
    public void setPhone(String phone) {
        this.phone = phone;
    }
    
    public String getIdPassportNumber() {
        return idPassportNumber;
    }
    
    public void setIdPassportNumber(String idPassportNumber) {
        this.idPassportNumber = idPassportNumber;
    }
    
    public String getAddress() {
        return address;
    }
    
    public void setAddress(String address) {
        this.address = address;
    }
    
    public String getEducation() {
        return education;
    }
    
    public void setEducation(String education) {
        this.education = education;
    }
    
    public String getExperience() {
        return experience;
    }
    
    public void setExperience(String experience) {
        this.experience = experience;
    }
    
    public String getSkills() {
        return skills;
    }
    
    public void setSkills(String skills) {
        this.skills = skills;
    }
    
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }

    public String getRace() { return race; }
    public void setRace(String race) { this.race = race; }

    public String getDisabilityStatus() { return disabilityStatus; }
    public void setDisabilityStatus(String disabilityStatus) { this.disabilityStatus = disabilityStatus; }

    public String getCitizenshipStatus() { return citizenshipStatus; }
    public void setCitizenshipStatus(String citizenshipStatus) { this.citizenshipStatus = citizenshipStatus; }
    public String getAlternativeEmail() { return alternativeEmail; }
    public void setAlternativeEmail(String alternativeEmail) { this.alternativeEmail = alternativeEmail; }
    public String getHomePhone() { return homePhone; }
    public void setHomePhone(String homePhone) { this.homePhone = homePhone; }
    public String getNationality() { return nationality; }
    public void setNationality(String nationality) { this.nationality = nationality; }
    public String getWorkPermitStatus() { return workPermitStatus; }
    public void setWorkPermitStatus(String workPermitStatus) { this.workPermitStatus = workPermitStatus; }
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

    public Boolean getDemographicsConsent() { return demographicsConsent; }
    public void setDemographicsConsent(Boolean demographicsConsent) { this.demographicsConsent = demographicsConsent; }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
    
    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
    
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
    
    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
    
    public List<DocumentResponse> getDocuments() {
        return documents;
    }
    
    public void setDocuments(List<DocumentResponse> documents) {
        this.documents = documents;
    }
    
    // Helper methods
    public boolean isDemographicsRedacted() { return demographicsRedacted; }
    public void setDemographicsRedacted(boolean demographicsRedacted) {
        this.demographicsRedacted = demographicsRedacted;
    }

    public String getFullName() {
        return name + " " + surname;
    }

    private static String maskIdNumber(String idNumber) {
        if (idNumber == null || idNumber.length() <= 4) {
            return idNumber;
        }
        return "*".repeat(idNumber.length() - 4) + idNumber.substring(idNumber.length() - 4);
    }
}