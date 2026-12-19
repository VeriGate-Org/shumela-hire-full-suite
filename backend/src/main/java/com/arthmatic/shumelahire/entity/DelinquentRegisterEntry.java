package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * One entry on IDC's internal fraud/non-delivery register (held by Corporate Secretariat) —
 * register item #17. Not a national register: an internal list of suppliers/individuals IDC has
 * flagged, checked by ID number. The field set here is a working guess pending CompSec confirming
 * their actual export columns — {@code category}/{@code reason}/{@code source} may need renaming
 * once that arrives, but {@code idNumber} (the match key) will not change.
 */
public class DelinquentRegisterEntry extends TenantAwareEntity {

    private String id;

    private String idNumber;

    private String name;

    private String category;

    private String reason;

    private String source;

    private LocalDateTime addedAt;

    public DelinquentRegisterEntry() {
        this.addedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getIdNumber() { return idNumber; }
    public void setIdNumber(String idNumber) { this.idNumber = idNumber; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public LocalDateTime getAddedAt() { return addedAt; }
    public void setAddedAt(LocalDateTime addedAt) { this.addedAt = addedAt; }
}
