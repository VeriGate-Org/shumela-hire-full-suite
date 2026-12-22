package com.arthmatic.shumelahire.entity;

/**
 * Which section of the real IDC interview rating form (HR Interview Guide / Line Manager Interview
 * Guide) a question belongs to — register #90. {@code MOTIVATIONAL} is included for completeness
 * even though neither source template shows a 1–5 score for that section (see the register #90
 * plan's Open Questions) — section-average computation only ever applies to scored categories.
 */
public enum InterviewQuestionCategory {
    TECHNICAL,
    BEHAVIOURAL,
    MOTIVATIONAL
}
