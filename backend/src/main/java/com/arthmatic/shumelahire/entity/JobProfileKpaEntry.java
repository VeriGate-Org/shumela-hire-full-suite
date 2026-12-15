package com.arthmatic.shumelahire.entity;

import java.util.List;

/**
 * One Key Performance Area row on a {@link JobProfileVersion}. The source document nests two
 * levels under some categories (e.g. "FUNCTIONAL OPERATIONS MANAGEMENT" has several named
 * sub-headings, each with its own bullet list) and none under others (e.g. "Learning and Growth"
 * has bullets directly) — a flat, repeatable list of these rows captures both shapes without true
 * recursion: a category with no sub-heading just leaves {@link #subheading} null.
 */
public class JobProfileKpaEntry {

    private String category;

    private String subheading;

    private List<String> objectives;

    private Integer sortOrder = 0;

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getSubheading() { return subheading; }
    public void setSubheading(String subheading) { this.subheading = subheading; }

    public List<String> getObjectives() { return objectives; }
    public void setObjectives(List<String> objectives) { this.objectives = objectives; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
}
