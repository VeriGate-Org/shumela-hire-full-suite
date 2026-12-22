package com.arthmatic.shumelahire.entity;

/**
 * The standard extracts offered on the Reports &gt; Standard Extracts page. Closed set, validated
 * at the controller boundary — register #64 found {@code ReportExportService} accepting and
 * "completing" any string at all, including ones with no corresponding generator.
 * <p>
 * {@code PAYROLL_SUMMARY} is deliberately absent: ShumelaHire has no payroll-run entity (gross
 * pay, deductions, net pay) anywhere — {@code SapPayrollTransmission} only logs the transmission
 * of an offer to SAP, it carries no pay figures. A "Payroll Summary" built from that would be a
 * fabricated report wearing a real-sounding name, the exact failure mode this register item
 * exists to close. Removed from the UI's report-type list for the same reason.
 */
public enum StandardReportType {
    EMPLOYEE_ROSTER,
    HEADCOUNT,
    TURNOVER,
    LEAVE_BALANCES,
    TRAINING_COMPLETION,
    CERTIFICATIONS,
    RECRUITMENT_PIPELINE,
    DIVERSITY,
    ATTENDANCE
}
