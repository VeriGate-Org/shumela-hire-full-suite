package com.arthmatic.shumelahire.entity;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;

/**
 * Register #43 — a recruiter proactively asking a specific agency to source for an open role,
 * reachable from the job posting itself. Distinct from {@link AgencySubmission}, which is staff
 * logging a candidate an agency already sent: a request states intent and notifies the agency up
 * front; the candidates it leads to still arrive as ordinary {@code AgencySubmission} rows, now
 * optionally traceable back to the request that prompted them.
 */
public class AgencySourcingRequest extends TenantAwareEntity {

    private String id;

    private AgencyProfile agency;

    private JobPosting jobPosting;

    @NotBlank
    private String requestedBy;

    private LocalDateTime requestedAt;

    private String message;

    private AgencySourcingRequestStatus status = AgencySourcingRequestStatus.SENT;

    public AgencySourcingRequest() {
        this.requestedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public AgencyProfile getAgency() { return agency; }
    public void setAgency(AgencyProfile agency) { this.agency = agency; }

    public JobPosting getJobPosting() { return jobPosting; }
    public void setJobPosting(JobPosting jobPosting) { this.jobPosting = jobPosting; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public LocalDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public AgencySourcingRequestStatus getStatus() { return status; }
    public void setStatus(AgencySourcingRequestStatus status) { this.status = status; }
}
