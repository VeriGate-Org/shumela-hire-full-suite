package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.dto.ReportScheduleResponse;
import com.arthmatic.shumelahire.dto.ReportTemplateResponse;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.ReportScheduleRunner;
import com.arthmatic.shumelahire.service.ReportScheduleService;
import com.arthmatic.shumelahire.service.ReportTemplateService;
import com.arthmatic.shumelahire.service.ReportingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'EXECUTIVE', 'HIRING_MANAGER')")
public class ReportingController {

    @Autowired
    private ReportingService reportingService;

    @Autowired
    private ReportTemplateService reportTemplateService;

    @Autowired
    private ReportScheduleService reportScheduleService;

    @Autowired
    private ReportScheduleRunner reportScheduleRunner;

    @Autowired
    private TenantDataRepository tenantRepository;

    // CSV Export Endpoints

    @GetMapping("/applications/csv")
    public ResponseEntity<String> exportApplicationsCSV(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String status) {
        
        LocalDateTime start = startDate != null ? 
            LocalDateTime.parse(startDate + "T00:00:00") : 
            LocalDateTime.now().minusMonths(3);
        LocalDateTime end = endDate != null ? 
            LocalDateTime.parse(endDate + "T23:59:59") : 
            LocalDateTime.now();

        String csv = reportingService.generateApplicationsCSV(start, end, status);

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=applications_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    // Register #103: widened to RECRUITER here only, not the whole controller — the class-level
    // role list stays the floor for the other report types (executive-summary etc. are not a
    // Recruiter's business), same narrowing/widening-per-endpoint pattern VacancyReportController
    // already uses. A method-level @PreAuthorize replaces the class-level one entirely in Spring,
    // so every other role that could already reach this endpoint is listed again explicitly.
    @GetMapping("/interviews/csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'EXECUTIVE', 'HIRING_MANAGER', 'RECRUITER')")
    public ResponseEntity<String> exportInterviewsCSV(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {

        LocalDateTime start = startDate != null ?
            LocalDateTime.parse(startDate + "T00:00:00") :
            LocalDateTime.now().minusMonths(3);
        LocalDateTime end = endDate != null ?
            LocalDateTime.parse(endDate + "T23:59:59") :
            LocalDateTime.now();

        String csv = reportingService.generateInterviewsCSV(start, end);

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=interviews_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    @GetMapping("/interviews/pdf")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'EXECUTIVE', 'HIRING_MANAGER', 'RECRUITER')")
    public ResponseEntity<byte[]> exportInterviewsPdf(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) throws java.io.IOException {

        LocalDateTime start = startDate != null ?
            LocalDateTime.parse(startDate + "T00:00:00") :
            LocalDateTime.now().minusMonths(3);
        LocalDateTime end = endDate != null ?
            LocalDateTime.parse(endDate + "T23:59:59") :
            LocalDateTime.now();

        byte[] pdf = reportingService.generateInterviewsPdf(start, end);

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=interviews_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".pdf");
        headers.add("Content-Type", "application/pdf");

        return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
    }

    @GetMapping("/applicants/csv")
    public ResponseEntity<String> exportApplicantsCSV() {
        
        String csv = reportingService.generateApplicantsCSV();

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=applicants_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    // Analytics Reports

    @GetMapping("/performance/csv")
    public ResponseEntity<String> exportPerformanceReportCSV(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        
        LocalDateTime start = startDate != null ? 
            LocalDateTime.parse(startDate + "T00:00:00") : 
            LocalDateTime.now().minusMonths(6);
        LocalDateTime end = endDate != null ? 
            LocalDateTime.parse(endDate + "T23:59:59") : 
            LocalDateTime.now();

        String csv = reportingService.generatePerformanceReportCSV(start, end);

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=performance_report_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    @GetMapping("/hiring-trends/csv")
    public ResponseEntity<String> exportHiringTrendsCSV() {
        
        String csv = reportingService.generateHiringTrendsCSV();

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=hiring_trends_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    @GetMapping("/interviewer-performance/csv")
    public ResponseEntity<String> exportInterviewerPerformanceCSV() {
        
        String csv = reportingService.generateInterviewerPerformanceCSV();

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=interviewer_performance_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    @GetMapping("/executive-summary/csv")
    public ResponseEntity<String> exportExecutiveSummaryCSV(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        
        LocalDateTime start = startDate != null ? 
            LocalDateTime.parse(startDate + "T00:00:00") : 
            LocalDateTime.now().minusMonths(6);
        LocalDateTime end = endDate != null ? 
            LocalDateTime.parse(endDate + "T23:59:59") : 
            LocalDateTime.now();

        String csv = reportingService.generateExecutiveSummaryCSV(start, end);

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=executive_summary_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    // Custom Report Generation

    @PostMapping("/custom/csv")
    public ResponseEntity<String> exportCustomReportCSV(@RequestBody Map<String, Object> reportConfig) {
        
        String csv = reportingService.generateCustomReport(reportConfig);

        String reportType = (String) reportConfig.get("reportType");
        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", "attachment; filename=custom_" + reportType + "_" + 
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        headers.add("Content-Type", "text/csv");

        return new ResponseEntity<>(csv, headers, HttpStatus.OK);
    }

    // Bulk Export

    @PostMapping("/bulk/zip")
    public ResponseEntity<byte[]> exportBulkReportsZip(@RequestBody Map<String, Object> exportConfig) {
        try {
            @SuppressWarnings("unchecked")
            List<String> reportTypes = (List<String>) exportConfig.get("reportTypes");
            
            String startDateStr = (String) exportConfig.get("startDate");
            String endDateStr = (String) exportConfig.get("endDate");
            
            LocalDateTime startDate = startDateStr != null ? 
                LocalDateTime.parse(startDateStr + "T00:00:00") : 
                LocalDateTime.now().minusMonths(3);
            LocalDateTime endDate = endDateStr != null ? 
                LocalDateTime.parse(endDateStr + "T23:59:59") : 
                LocalDateTime.now();

            byte[] zipData = reportingService.generateBulkExportZip(reportTypes, startDate, endDate);

            HttpHeaders headers = new HttpHeaders();
            headers.add("Content-Disposition", "attachment; filename=bulk_reports_" + 
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".zip");
            headers.add("Content-Type", "application/zip");

            return new ResponseEntity<>(zipData, headers, HttpStatus.OK);
            
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // Report Template CRUD Endpoints

    @GetMapping("/types")
    public ResponseEntity<List<ReportTemplateResponse>> getReportTemplates(Authentication auth) {
        String email = extractEmail(auth);
        List<ReportTemplateResponse> reports = reportTemplateService.getReportsForUser(email);
        return ResponseEntity.ok(reports);
    }

    @PostMapping
    public ResponseEntity<ReportTemplateResponse> createReport(
            @RequestBody Map<String, Object> config, Authentication auth) {
        String email = extractEmail(auth);
        ReportTemplateResponse created = reportTemplateService.createReport(config, email);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public ResponseEntity<ReportTemplateResponse> updateReport(
            @PathVariable String id, @RequestBody Map<String, Object> config) {
        return ResponseEntity.ok(reportTemplateService.updateReport(id, config));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteReport(@PathVariable String id) {
        reportTemplateService.deleteReport(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/run")
    public ResponseEntity<ReportTemplateResponse> markReportRun(@PathVariable String id) {
        return ResponseEntity.ok(reportTemplateService.incrementRunCount(id));
    }

    @PostMapping("/{id}/duplicate")
    public ResponseEntity<ReportTemplateResponse> duplicateReport(
            @PathVariable String id, Authentication auth) {
        String email = extractEmail(auth);
        return ResponseEntity.status(HttpStatus.CREATED).body(reportTemplateService.duplicateReport(id, email));
    }

    @PostMapping("/{id}/share")
    public ResponseEntity<ReportTemplateResponse> shareReport(@PathVariable String id) {
        return ResponseEntity.ok(reportTemplateService.shareReport(id));
    }

    private String extractEmail(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return jwt.getClaimAsString("email");
        }
        return auth != null ? auth.getName() : "system";
    }

    @GetMapping("/preview/{reportType}")
    public ResponseEntity<Map<String, Object>> previewReport(
            @PathVariable String reportType,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) Integer limit) {
        
        // Return preview data for the frontend
        Map<String, Object> preview = Map.of(
            "reportType", reportType,
            "estimatedRows", getEstimatedRowCount(reportType, startDate, endDate),
            "availableFields", getAvailableFields(reportType),
            "sampleData", getSampleData(reportType, limit != null ? limit : 5)
        );
        
        return ResponseEntity.ok(preview);
    }

    // Helper Methods

    private int getEstimatedRowCount(String reportType, String startDate, String endDate) {
        // Simplified estimation logic
        switch (reportType.toLowerCase()) {
            case "applications":
                return 150; // Estimated based on typical volume
            case "interviews":
                return 75;
            case "applicants":
                return 50;
            default:
                return 10;
        }
    }

    private List<String> getAvailableFields(String reportType) {
        switch (reportType.toLowerCase()) {
            case "applications":
                return List.of("id", "applicant_name", "email", "job_title", "status", "rating", "submitted_date", "source");
            case "interviews":
                return List.of("id", "applicant_name", "job_title", "interview_type", "status", "scheduled_date", "interviewer", "rating", "recommendation");
            case "applicants":
                return List.of("id", "full_name", "email", "phone", "location", "experience", "skills", "source", "linkedin", "created_date");
            default:
                return List.of();
        }
    }

    private List<Map<String, Object>> getSampleData(String reportType, int limit) {
        // Return sample data structure for preview
        switch (reportType.toLowerCase()) {
            case "applications":
                return List.of(
                    Map.of("id", 1, "applicant_name", "John Doe", "email", "john@example.com", "job_title", "Software Engineer", "status", "Under Review"),
                    Map.of("id", 2, "applicant_name", "Jane Smith", "email", "jane@example.com", "job_title", "Product Manager", "status", "Interviewed")
                );
            case "interviews":
                return List.of(
                    Map.of("id", 1, "applicant_name", "John Doe", "interview_type", "Technical", "status", "Completed", "rating", 4.2),
                    Map.of("id", 2, "applicant_name", "Jane Smith", "interview_type", "Behavioral", "status", "Scheduled", "rating", null)
                );
            default:
                return List.of();
        }
    }

    // -- Report Scheduling ----------------------------------------------------
    //
    // These used to be two placeholders: POST /schedule answered {"scheduled": false, "message":
    // "...will be available in future version"} and GET /scheduled returned an empty list
    // unconditionally, because there was no entity, repository or table behind them. The frontend's
    // create form only updated its own React state, so a schedule survived until the user navigated
    // away. All of it is real now.

    @GetMapping("/scheduled")
    public ResponseEntity<List<ReportScheduleResponse>> getScheduledReports() {
        return ResponseEntity.ok(reportScheduleService.list());
    }

    @PostMapping("/schedule")
    public ResponseEntity<?> scheduleReport(@RequestBody Map<String, Object> config, Authentication auth) {
        try {
            String email = extractEmail(auth);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(reportScheduleService.create(config, email));
        } catch (IllegalArgumentException e) {
            // The message names the field and what was wrong with it, so the form can show it.
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/schedule/{id}")
    public ResponseEntity<?> updateSchedule(@PathVariable String id,
                                            @RequestBody Map<String, Object> updates) {
        try {
            return ResponseEntity.ok(reportScheduleService.update(id, updates));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/schedule/{id}/toggle")
    public ResponseEntity<?> toggleSchedule(@PathVariable String id,
                                            @RequestBody Map<String, Object> body) {
        try {
            boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
            return ResponseEntity.ok(reportScheduleService.setEnabled(id, enabled));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/schedule/{id}")
    public ResponseEntity<?> deleteSchedule(@PathVariable String id) {
        try {
            reportScheduleService.delete(id);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    /**
     * Run a schedule now and record the real outcome.
     *
     * <p>Register #65: this used to record success from {@code incrementRunCount} succeeding —
     * an unrelated side effect — without ever attempting delivery, so it reported success even
     * with no email channel configured. It now goes through the same {@link ReportScheduleRunner}
     * path the scheduled cron sweep uses: a failure is recorded with the real reason, which is what
     * lets the Reports page say that somebody is waiting on a report that did not arrive.
     */
    @PostMapping("/schedule/{id}/run")
    public ResponseEntity<?> runScheduleNow(@PathVariable String id) {
        try {
            var schedule = reportScheduleService.findEntity(id)
                    .orElseThrow(() -> new IllegalArgumentException("Report schedule not found: " + id));
            Tenant tenant = tenantRepository.findById(TenantContext.requireCurrentTenant()).orElse(null);

            reportScheduleRunner.runOne(new ReportScheduleResponse(schedule), tenant);
            return ResponseEntity.ok(reportScheduleService.findEntity(id)
                    .map(ReportScheduleResponse::new)
                    .orElseThrow(() -> new IllegalArgumentException("Report schedule not found: " + id)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    /** Enabled schedules that have fallen due. The endpoint a runner polls. */
    @GetMapping("/scheduled/due")
    public ResponseEntity<List<ReportScheduleResponse>> getDueSchedules() {
        return ResponseEntity.ok(reportScheduleService.due());
    }
}
