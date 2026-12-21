package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * A persisted record of one delinquent-register check run — register #84. {@code check()} was
 * previously a live, on-demand lookup against the CSV register that saved nothing; there was no
 * way to ask "was this application ever checked, and did it come back clear" after the fact. This
 * entity is append-only history, one row per run, same reasoning {@link ReferenceCheck} already
 * applies — not upserted into a single per-application row, since a later re-check against an
 * updated register is a new event worth keeping, not a correction of the old one.
 * <p>
 * {@code matchedName}/{@code matchedCategory}/{@code matchedReason} are null when
 * {@code matched == false} — same snapshot shape {@link com.arthmatic.shumelahire.dto.DelinquentRegisterCheckResult}
 * already returns, persisted this time.
 */
public class DelinquentRegisterCheckRecord extends TenantAwareEntity {

    private String id;

    @JsonIgnore
    @NotNull(message = "Application is required")
    private Application application;

    private boolean matched;

    private String matchedName;

    private String matchedCategory;

    private String matchedReason;

    @NotNull(message = "Checked-by actor is required")
    private String checkedByUserId;

    private LocalDateTime checkedAt;

    public DelinquentRegisterCheckRecord() {
        this.checkedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Application getApplication() { return application; }
    public void setApplication(Application application) { this.application = application; }

    public boolean isMatched() { return matched; }
    public void setMatched(boolean matched) { this.matched = matched; }

    public String getMatchedName() { return matchedName; }
    public void setMatchedName(String matchedName) { this.matchedName = matchedName; }

    public String getMatchedCategory() { return matchedCategory; }
    public void setMatchedCategory(String matchedCategory) { this.matchedCategory = matchedCategory; }

    public String getMatchedReason() { return matchedReason; }
    public void setMatchedReason(String matchedReason) { this.matchedReason = matchedReason; }

    public String getCheckedByUserId() { return checkedByUserId; }
    public void setCheckedByUserId(String checkedByUserId) { this.checkedByUserId = checkedByUserId; }

    public LocalDateTime getCheckedAt() { return checkedAt; }
    public void setCheckedAt(LocalDateTime checkedAt) { this.checkedAt = checkedAt; }
}
