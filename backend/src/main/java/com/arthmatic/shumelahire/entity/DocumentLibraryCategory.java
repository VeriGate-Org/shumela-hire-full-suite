package com.arthmatic.shumelahire.entity;

/**
 * What a {@link DocumentLibraryItem} is for — register item #56. Starts with
 * {@code INTERVIEW_GUIDE} (the first wired-up consumer, on {@code Interview}); the enum exists so
 * other recurring recruitment documents can be added later without a second migration — DynamoDB
 * enums are just strings.
 */
public enum DocumentLibraryCategory {
    INTERVIEW_GUIDE,
    OTHER
}
