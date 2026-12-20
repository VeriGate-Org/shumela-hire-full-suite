package com.arthmatic.shumelahire.dto;

import jakarta.validation.constraints.NotBlank;

public class DepartmentRequest {

    @NotBlank(message = "Department name is required")
    private String name;

    private String description;
    /** HR Manager who approves this department's requisitions by default; null to clear. */
    private String hrManagerId;

    public DepartmentRequest() {}

    public DepartmentRequest(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getHrManagerId() { return hrManagerId; }
    public void setHrManagerId(String hrManagerId) { this.hrManagerId = hrManagerId; }
}
