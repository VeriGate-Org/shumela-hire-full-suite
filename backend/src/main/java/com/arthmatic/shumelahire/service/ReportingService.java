package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionScore;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.service.InterviewScoringService.SectionAverage;
import com.arthmatic.shumelahire.service.pdf.CandidateComparisonPdfRenderer;
import com.arthmatic.shumelahire.service.pdf.InterviewsReportPdfRenderer;
import com.arthmatic.shumelahire.service.scoring.CandidateComparisonService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class ReportingService {

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private InterviewDataRepository interviewRepository;

    @Autowired
    private InterviewFeedbackDataRepository interviewFeedbackRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private InterviewScoringService interviewScoringService;

    @Autowired
    private CandidateComparisonService candidateComparisonService;

    @Autowired
    private PerformanceAnalyticsService performanceAnalyticsService;

    // CSV Generation Methods

    public String generateApplicationsCSV(LocalDateTime startDate, LocalDateTime endDate, String status) {
        StringBuilder csv = new StringBuilder();
        
        // CSV Headers
        csv.append("ID,Applicant Name,Email,Job Title,Status,Rating,Submitted Date,Updated Date,Experience,Skills\n");
        
        // Get applications data
        List<Application> applications;
        if (startDate != null && endDate != null) {
            applications = applicationRepository.findApplicationsSubmittedBetween(startDate, endDate);
        } else {
            applications = applicationRepository.findAll();
        }
        if (status != null) {
            applications = applications.stream()
                .filter(a -> status.equals(a.getStatus().name()))
                .collect(Collectors.toList());
        }
        
        for (var app : applications) {
            csv.append(String.format("\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"\n",
                app.getId(),
                app.getApplicant().getFullName(),
                app.getApplicant().getEmail(),
                app.getJobTitle(),
                app.getStatus(),
                app.getRating() != null ? app.getRating() : "",
                app.getSubmittedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                app.getUpdatedAt() != null ? app.getUpdatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : "",
                app.getApplicant().getExperience() != null ? app.getApplicant().getExperience() : "",
                app.getApplicant().getSkills() != null ? app.getApplicant().getSkills().replace("\"", "\"\"") : ""
            ));
        }
        
        return csv.toString();
    }

    /**
     * One row of the Interviews report, resolved once and shared by every output format (CSV,
     * PDF) so the interviewer lookup, legacy per-panelist averages and the structured per-question
     * category averages (register #90/#101/#102) are each computed exactly once per interview,
     * not once per format.
     */
    public static final class InterviewReportRow {
        public final String id;
        public final String applicantName;
        public final String jobTitle;
        public final String interviewType;
        public final String status;
        public final LocalDateTime scheduledDate;
        public final String interviewerName;
        public final Integer rating;
        public final Double technicalScore;
        public final Double communicationScore;
        public final Double culturalScore;
        public final Map<InterviewQuestionCategory, SectionAverage> structuredScores;
        public final String recommendation;
        public final String feedback;

        public InterviewReportRow(String id, String applicantName, String jobTitle, String interviewType, String status,
                            LocalDateTime scheduledDate, String interviewerName, Integer rating,
                            Double technicalScore, Double communicationScore, Double culturalScore,
                            Map<InterviewQuestionCategory, SectionAverage> structuredScores,
                            String recommendation, String feedback) {
            this.id = id;
            this.applicantName = applicantName;
            this.jobTitle = jobTitle;
            this.interviewType = interviewType;
            this.status = status;
            this.scheduledDate = scheduledDate;
            this.interviewerName = interviewerName;
            this.rating = rating;
            this.technicalScore = technicalScore;
            this.communicationScore = communicationScore;
            this.culturalScore = culturalScore;
            this.structuredScores = structuredScores;
            this.recommendation = recommendation;
            this.feedback = feedback;
        }
    }

    private List<InterviewReportRow> buildInterviewReportRows(List<Interview> interviews) {
        // Batched the same way InterviewService.hydrateInterviews resolves application/applicant
        // data — one findById per distinct interviewerId, not one per interview — since
        // Interview.interviewerName (the denormalised field this report used to read) is never
        // actually set anywhere in the codebase and was permanently blank for every interview.
        Set<String> interviewerIds = interviews.stream()
                .map(Interview::getInterviewerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, String> interviewerNamesById = new HashMap<>();
        for (String interviewerId : interviewerIds) {
            userRepository.findById(interviewerId)
                    .ifPresent(u -> interviewerNamesById.put(interviewerId, (u.getFirstName() + " " + u.getLastName()).trim()));
        }

        // Interview.application is never populated by DynamoInterviewRepository.toEntity — only
        // applicationId is (the nested object is an InterviewService.hydrateInterviews concern,
        // which this report never called). Both generateInterviewsCSV's bulk path and the
        // single-interview download (register #104) fed that always-null application straight
        // into interview.getApplication().getApplicant().getFullName() below, NullPointerException
        // on every real interview — invisible in ReportingServiceInterviewCsvTest, whose fixtures
        // call interview.setApplication(...) directly and never go through the real repository.
        Set<String> applicationIds = interviews.stream()
                .map(Interview::getApplicationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Application> applicationsById = new HashMap<>();
        for (String applicationId : applicationIds) {
            applicationRepository.findById(applicationId).ifPresent(app -> applicationsById.put(applicationId, app));
        }
        Map<String, Applicant> fallbackApplicantsById = resolveFallbackApplicants(applicationsById.values());

        List<InterviewReportRow> rows = new ArrayList<>();
        for (Interview interview : interviews) {
            // Interview.technicalScore/communicationScore/culturalFitScore are never populated by
            // any live code path — submitFeedback only ever sets these on the per-panelist
            // InterviewFeedback row, not on Interview itself. These columns were permanently blank
            // for every interview this report has ever generated; averaged from the real,
            // populated per-panelist data instead.
            Double avgTechnical = averageFeedbackScore(interview.getId(), InterviewFeedback::getTechnicalSkills);
            Double avgCommunication = averageFeedbackScore(interview.getId(), InterviewFeedback::getCommunicationSkills);
            Double avgCultural = averageFeedbackScore(interview.getId(), InterviewFeedback::getCulturalFit);
            // An interview scored via the structured per-question flow (register #90/#99) never
            // populates the three legacy fields above at all — its real scores live only here.
            Map<InterviewQuestionCategory, SectionAverage> structuredScores =
                    interviewScoringService.computeSectionAverages(interview.getId());

            Application application = interview.getApplicationId() != null
                    ? applicationsById.get(interview.getApplicationId())
                    : null;

            rows.add(new InterviewReportRow(
                    interview.getId(),
                    resolveApplicantName(application, fallbackApplicantsById),
                    application != null ? application.getJobTitle() : "",
                    String.valueOf(interview.getInterviewType()),
                    String.valueOf(interview.getStatus()),
                    interview.getScheduledDate(),
                    interview.getInterviewerId() != null
                            ? interviewerNamesById.getOrDefault(interview.getInterviewerId(), "")
                            : "",
                    interview.getRating(),
                    avgTechnical,
                    avgCommunication,
                    avgCultural,
                    structuredScores,
                    interview.getRecommendation() != null ? String.valueOf(interview.getRecommendation()) : "",
                    interview.getFeedback()
            ));
        }
        return rows;
    }

    /**
     * {@code Application.candidateName} is a denormalised convenience field, not guaranteed to be
     * set on every application (confirmed on a real interview whose report showed a blank
     * applicant and a literal "null" in the single-interview PDF's subtitle) — and
     * {@code Application.applicant} is only ever loaded as an id-only stub by the repository, so
     * {@code resolveCandidateName()} has nothing to fall back to either. Batches a real
     * {@code Applicant} fetch for exactly the applications that need one, the same
     * fetch-by-distinct-id discipline this method already uses for interviewers and applications.
     */
    private Map<String, Applicant> resolveFallbackApplicants(Collection<Application> applications) {
        Set<String> applicantIdsNeedingFallback = applications.stream()
                .filter(app -> {
                    String name = app.resolveCandidateName();
                    return (name == null || name.isBlank()) && app.getApplicant() != null && app.getApplicant().getId() != null;
                })
                .map(app -> app.getApplicant().getId())
                .collect(Collectors.toSet());

        Map<String, Applicant> result = new HashMap<>();
        for (String applicantId : applicantIdsNeedingFallback) {
            applicantRepository.findById(applicantId).ifPresent(a -> result.put(applicantId, a));
        }
        return result;
    }

    private static String resolveApplicantName(Application application, Map<String, Applicant> fallbackApplicantsById) {
        if (application == null) return "";
        String name = application.resolveCandidateName();
        if (name != null && !name.isBlank()) return name;

        if (application.getApplicant() != null && application.getApplicant().getId() != null) {
            Applicant fallback = fallbackApplicantsById.get(application.getApplicant().getId());
            if (fallback != null) {
                String fullName = fallback.getFullName();
                if (fullName != null && !fullName.isBlank()) return fullName;
            }
        }
        return "";
    }

    public String generateInterviewsCSV(LocalDateTime startDate, LocalDateTime endDate) {
        StringBuilder csv = new StringBuilder();

        csv.append("ID,Applicant Name,Job Title,Interview Type,Status,Scheduled Date,Interviewer,Rating,"
                + "Technical Score,Communication Score,Cultural Score,"
                + "Structured Technical,Structured Behavioural,Structured Motivational,"
                + "Recommendation,Feedback\n");

        List<Interview> interviews = interviewRepository.findByScheduledAtBetween(startDate, endDate);
        for (InterviewReportRow row : buildInterviewReportRows(interviews)) {
            SectionAverage technical = row.structuredScores.get(InterviewQuestionCategory.TECHNICAL);
            SectionAverage behavioural = row.structuredScores.get(InterviewQuestionCategory.BEHAVIOURAL);
            SectionAverage motivational = row.structuredScores.get(InterviewQuestionCategory.MOTIVATIONAL);
            csv.append(String.format("\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"\n",
                row.id,
                row.applicantName,
                row.jobTitle,
                row.interviewType,
                row.status,
                row.scheduledDate.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                row.interviewerName,
                row.rating != null ? row.rating : "",
                row.technicalScore != null ? row.technicalScore : "",
                row.communicationScore != null ? row.communicationScore : "",
                row.culturalScore != null ? row.culturalScore : "",
                technical != null ? technical.average() : "",
                behavioural != null ? behavioural.average() : "",
                motivational != null ? motivational.average() : "",
                row.recommendation,
                row.feedback != null ? row.feedback.replace("\"", "\"\"") : ""
            ));
        }

        return csv.toString();
    }

    /** Same data as {@link #generateInterviewsCSV}, rendered as a branded, paginated PDF table —
     *  register #103. Row height is fixed, so the total page count (needed for "Page X of Y" in
     *  the footer, written once per page as it's drawn) is computed upfront from the row count,
     *  the same trick {@code VacancyReportService}'s Shortlist Pack already uses for its own
     *  one-page-per-candidate layout, rather than a second render pass. */
    public byte[] generateInterviewsPdf(LocalDateTime startDate, LocalDateTime endDate) throws IOException {
        List<Interview> interviews = interviewRepository.findByScheduledAtBetween(startDate, endDate);
        List<InterviewReportRow> rows = buildInterviewReportRows(interviews);
        return InterviewsReportPdfRenderer.render(rows, startDate, endDate);
    }

    /** One panelist's score and optional write-up against one question, with the panelist's real
     *  name already resolved — register #114. {@code InterviewQuestionScore} snapshots the
     *  question text and category at scoring time (so a later question-bank edit never
     *  retroactively changes what a past score was actually scored against); this just adds the
     *  one thing it doesn't carry — a real name instead of a bare {@code panelistUserId}. */
    public static final class QuestionScoreDetail {
        public final String panelistName;
        public final InterviewQuestionCategory category;
        public final String questionText;
        public final Integer score;
        public final String note;

        public QuestionScoreDetail(String panelistName, InterviewQuestionCategory category, String questionText,
                                    Integer score, String note) {
            this.panelistName = panelistName;
            this.category = category;
            this.questionText = questionText;
            this.score = score;
            this.note = note;
        }
    }

    /** The same report, scoped to one interview — register #104. Lets a Recruiter/HR Manager/Admin
     *  download a candidate's scores right from the Application page (where {@code
     *  InterviewSummaryPanel} already shows them on screen) instead of generating the bulk,
     *  whole-date-range report from the Reports page and finding the one row that matters.
     *
     *  <p>Register #114: also carries the real per-question write-ups, not just the per-category
     *  averages {@link #buildInterviewReportRows} already resolves — doesn't belong in the bulk
     *  report (one row per interview there; a panel of 2-3 scoring 13 questions each is 26-39+
     *  variable-length rows, which does not fit a fixed-row-height table), but this document is
     *  already scoped to one interview, so there's no shape conflict here. */
    public byte[] generateSingleInterviewReportPdf(String interviewId) throws IOException {
        Interview interview = interviewRepository.findById(interviewId)
                .orElseThrow(() -> new IllegalArgumentException("Interview not found"));
        InterviewReportRow row = buildInterviewReportRows(List.of(interview)).get(0);
        // row.applicantName can be blank (no candidateName on file and no resolvable Applicant
        // either) — "Candidate", the same fallback NotificationService already uses for this
        // exact gap, not a literal "null" from unguarded string concatenation.
        String applicantLabel = row.applicantName != null && !row.applicantName.isBlank() ? row.applicantName : "Candidate";
        String subtitle = applicantLabel + (row.jobTitle != null && !row.jobTitle.isBlank() ? " — " + row.jobTitle : "");

        List<InterviewQuestionScore> rawScores = interviewScoringService.getScoresForInterview(interviewId);
        Set<String> panelistIds = rawScores.stream()
                .map(InterviewQuestionScore::getPanelistUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, String> panelistNamesById = new HashMap<>();
        for (String panelistId : panelistIds) {
            userRepository.findById(panelistId)
                    .ifPresent(u -> panelistNamesById.put(panelistId, (u.getFirstName() + " " + u.getLastName()).trim()));
        }
        List<QuestionScoreDetail> questionScores = rawScores.stream()
                .map(s -> new QuestionScoreDetail(
                        panelistNamesById.getOrDefault(s.getPanelistUserId(), "Panelist"),
                        s.getCategory(),
                        s.getQuestionTextSnapshot(),
                        s.getScore(),
                        s.getNote()))
                .toList();

        return InterviewsReportPdfRenderer.renderSingleInterviewWithDetail(row, subtitle, questionScores);
    }

    /** Register #124 (planned): a branded, landscape PDF export of the candidate comparison
     *  screen (register #115). Reuses the same {@code getComparison} the screen itself calls, so
     *  there's exactly one place that computes the weighted scores — this never re-derives them.
     *  Lets {@code getComparison}'s own {@code IllegalArgumentException} (unknown requisition)
     *  propagate untouched, the same as every other {@code generate*} method here. */
    public byte[] generateCandidateComparisonPdf(String requisitionId) throws IOException {
        CandidateComparisonResponse response = candidateComparisonService.getComparison(requisitionId);
        return CandidateComparisonPdfRenderer.render(response);
    }

    public String generateApplicantsCSV() {
        StringBuilder csv = new StringBuilder();
        
        // CSV Headers
        csv.append("ID,Full Name,Email,Phone,Location,Experience,Skills,Source,LinkedIn,Created Date\n");
        
        // Get all applicants
        var applicants = applicantRepository.findAll();
        
        for (var applicant : applicants) {
            csv.append(String.format("\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"\n",
                applicant.getId(),
                applicant.getFullName(),
                applicant.getEmail(),
                applicant.getPhone() != null ? applicant.getPhone() : "",
                applicant.getLocation() != null ? applicant.getLocation() : "",
                applicant.getExperience() != null ? applicant.getExperience() : "",
                applicant.getSkills() != null ? applicant.getSkills().replace("\"", "\"\"") : "",
                applicant.getSource() != null ? applicant.getSource() : "",
                applicant.getLinkedinUrl() != null ? applicant.getLinkedinUrl() : "",
                applicant.getCreatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            ));
        }
        
        return csv.toString();
    }

    // Analytics Reports

    public String generatePerformanceReportCSV(LocalDateTime startDate, LocalDateTime endDate) {
        StringBuilder csv = new StringBuilder();
        
        Map<String, Object> analytics = performanceAnalyticsService.getRecruitmentMetrics();
        Map<String, Object> interviewMetrics = performanceAnalyticsService.getInterviewPerformanceAnalytics();
        
        // Performance Summary Report
        csv.append("ShumelaHire Performance Report\n");
        csv.append("Generated on: ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append("\n");
        csv.append("Period: ").append(startDate.format(DateTimeFormatter.ISO_LOCAL_DATE)).append(" to ").append(endDate.format(DateTimeFormatter.ISO_LOCAL_DATE)).append("\n\n");
        
        // KPIs Section
        csv.append("KEY PERFORMANCE INDICATORS\n");
        csv.append("Metric,Value\n");
        
        Map<String, Object> timeToHire = (Map<String, Object>) analytics.get("timeToHire");
        Map<String, Object> conversionRates = (Map<String, Object>) analytics.get("conversionRates");
        Map<String, Object> schedulingMetrics = (Map<String, Object>) interviewMetrics.get("schedulingMetrics");

        csv.append("Average Time to Hire (days),").append(timeToHire.get("averageDays")).append("\n");
        csv.append("Overall Conversion Rate (%),").append(conversionRates.get("overallConversion")).append("\n");
        // Register #66: Cost Per Hire removed — it was a flat hardcoded constant, not computed
        // from any tenant data, and no cost/spend entity exists anywhere to compute a real one.
        csv.append("Total Interviews Conducted,").append(schedulingMetrics.get("totalInterviews")).append("\n");
        csv.append("Interview Completion Rate (%),").append(schedulingMetrics.get("completionRate")).append("\n");
        
        csv.append("\n");
        
        // Source Effectiveness
        csv.append("RECRUITMENT SOURCE EFFECTIVENESS\n");
        csv.append("Source,Total Applications,Hires,Conversion Rate (%)\n");
        
        Map<String, Object> sourceData = (Map<String, Object>) analytics.get("sourceEffectiveness");
        Map<String, Map<String, Object>> bySource = (Map<String, Map<String, Object>>) sourceData.get("bySource");
        
        for (Map.Entry<String, Map<String, Object>> entry : bySource.entrySet()) {
            Map<String, Object> data = entry.getValue();
            csv.append(entry.getKey()).append(",")
               .append(data.get("totalApplications")).append(",")
               .append(data.get("hires")).append(",")
               .append(data.get("conversionRate")).append("\n");
        }
        
        return csv.toString();
    }

    public String generateHiringTrendsCSV() {
        StringBuilder csv = new StringBuilder();
        
        Map<String, Object> trends = performanceAnalyticsService.getHiringTrendsAnalysis();
        
        csv.append("HIRING TRENDS REPORT\n");
        csv.append("Generated on: ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append("\n\n");
        
        // Monthly trends
        csv.append("MONTHLY HIRING TRENDS\n");
        csv.append("Year,Month,Hires,Applications\n");
        
        List<Map<String, Object>> monthlyTrends = (List<Map<String, Object>>) trends.get("monthlyTrends");
        for (Map<String, Object> trend : monthlyTrends) {
            csv.append(trend.get("year")).append(",")
               .append(trend.get("month")).append(",")
               .append(trend.get("hires")).append(",")
               .append(trend.get("applications")).append("\n");
        }
        
        csv.append("\n");
        
        // Department patterns
        csv.append("DEPARTMENT HIRING PATTERNS\n");
        csv.append("Department,Total Hires\n");
        
        Map<String, Object> deptPatterns = (Map<String, Object>) trends.get("departmentPatterns");
        Map<String, Long> byDepartment = (Map<String, Long>) deptPatterns.get("byDepartment");
        
        for (Map.Entry<String, Long> entry : byDepartment.entrySet()) {
            csv.append(entry.getKey()).append(",").append(entry.getValue()).append("\n");
        }
        
        return csv.toString();
    }

    public String generateInterviewerPerformanceCSV() {
        StringBuilder csv = new StringBuilder();
        
        Map<String, Object> interviewAnalytics = performanceAnalyticsService.getInterviewPerformanceAnalytics();
        
        csv.append("INTERVIEWER PERFORMANCE REPORT\n");
        csv.append("Generated on: ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append("\n\n");
        
        csv.append("Interviewer,Total Interviews,Average Rating,Technical Score,Communication Score,Cultural Fit Score\n");
        
        List<Map<String, Object>> interviewerStats = (List<Map<String, Object>>) interviewAnalytics.get("interviewerStats");
        for (Map<String, Object> stat : interviewerStats) {
            csv.append(stat.get("interviewerName")).append(",")
               .append(stat.get("totalInterviews")).append(",")
               .append(stat.get("averageRating")).append(",")
               .append(stat.get("averageTechnicalScore")).append(",")
               .append(stat.get("averageCommunicationScore")).append(",")
               .append(stat.get("averageCulturalScore")).append("\n");
        }
        
        return csv.toString();
    }

    // Executive Summary Report
    public String generateExecutiveSummaryCSV(LocalDateTime startDate, LocalDateTime endDate) {
        StringBuilder csv = new StringBuilder();
        
        Map<String, Object> recruitmentMetrics = performanceAnalyticsService.getRecruitmentMetrics();
        Map<String, Object> interviewMetrics = performanceAnalyticsService.getInterviewPerformanceAnalytics();
        Map<String, Object> efficiencyMetrics = performanceAnalyticsService.getRecruitmentEfficiencyMetrics();
        
        csv.append("EXECUTIVE SUMMARY REPORT\n");
        csv.append("ShumelaHire Performance\n");
        csv.append("Report Period: ").append(startDate.format(DateTimeFormatter.ISO_LOCAL_DATE)).append(" to ").append(endDate.format(DateTimeFormatter.ISO_LOCAL_DATE)).append("\n");
        csv.append("Generated: ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append("\n\n");
        
        // Executive KPIs
        csv.append("EXECUTIVE KEY PERFORMANCE INDICATORS\n");
        csv.append("Metric,Current Value,Target,Status\n");
        
        Map<String, Object> timeToHire = (Map<String, Object>) recruitmentMetrics.get("timeToHire");
        Map<String, Object> conversionRates = (Map<String, Object>) recruitmentMetrics.get("conversionRates");

        double avgTimeToHire = (Double) timeToHire.get("averageDays");
        double overallConversion = (Double) conversionRates.get("overallConversion");

        csv.append("Average Time to Hire (days),").append(avgTimeToHire).append(",30,")
           .append(avgTimeToHire <= 30 ? "On Target" : "Needs Improvement").append("\n");
        csv.append("Overall Conversion Rate (%),").append(overallConversion).append(",15,")
           .append(overallConversion >= 15 ? "Exceeding" : "Below Target").append("\n");
        // Register #66: Cost per Hire row removed — it was a flat hardcoded constant, not
        // computed from any tenant data, and no cost/spend entity exists to compute a real one.

        csv.append("\n");
        
        // Process Efficiency
        csv.append("PROCESS EFFICIENCY ANALYSIS\n");
        csv.append("Area,Score,Recommendation\n");
        
        List<Map<String, Object>> bottlenecks = (List<Map<String, Object>>) efficiencyMetrics.get("bottlenecks");
        for (Map<String, Object> bottleneck : bottlenecks) {
            csv.append(bottleneck.get("stage")).append(",")
               .append(bottleneck.get("bottleneckScore")).append(",")
               .append(bottleneck.get("impact").equals("High") ? "Immediate attention required" : "Monitor closely")
               .append("\n");
        }
        
        csv.append("\n");
        
        // Strategic Recommendations
        csv.append("STRATEGIC RECOMMENDATIONS\n");
        csv.append("Priority,Area,Recommendation,Expected Impact\n");
        
        if (avgTimeToHire > 30) {
            csv.append("High,Hiring Speed,Streamline interview scheduling process,Reduce time-to-hire by 20%\n");
        }
        
        if (overallConversion < 15) {
            csv.append("High,Conversion Rate,Improve candidate screening and job matching,Increase conversion by 25%\n");
        }

        csv.append("Low,Process Automation,Implement additional automation tools,Improve efficiency by 30%\n");
        
        return csv.toString();
    }


    /**
     * A date out of a JSON body.
     *
     * <p>This read {@code (LocalDateTime) reportConfig.get("startDate")} against a
     * {@code Map<String, Object>} deserialised from JSON — where Jackson supplies a String. The cast
     * threw ClassCastException on every request that carried a date, so the endpoint answered 500
     * and nothing in the product called it.
     *
     * <p>Accepts a full timestamp or a plain date; a plain date is taken as the start of that day.
     */
    private LocalDateTime readDate(Object value) {
        if (value instanceof LocalDateTime dateTime) {
            return dateTime;
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return LocalDateTime.parse(text);
            } catch (java.time.format.DateTimeParseException notATimestamp) {
                return LocalDate.parse(text).atStartOfDay();
            }
        }
        return null;
    }

    // Custom Report Generator
    public String generateCustomReport(Map<String, Object> reportConfig) {
        StringBuilder csv = new StringBuilder();
        
        String reportType = (String) reportConfig.get("reportType");
        LocalDateTime startDate = readDate(reportConfig.get("startDate"));
        LocalDateTime endDate = readDate(reportConfig.get("endDate"));
        List<String> fields = (List<String>) reportConfig.get("fields");
        Map<String, String> filters = (Map<String, String>) reportConfig.get("filters");
        
        csv.append("CUSTOM REPORT: ").append(reportType.toUpperCase()).append("\n");
        csv.append("Period: ")
           .append(startDate == null ? "not stated" : startDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
           .append(" to ")
           .append(endDate == null ? "not stated" : endDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
           .append("\n");
        csv.append("Generated: ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append("\n\n");
        
        // Build headers based on selected fields
        csv.append(String.join(",", fields)).append("\n");
        
        // Generate data based on report type
        switch (reportType.toLowerCase()) {
            case "applications":
                return generateCustomApplicationsReport(csv, startDate, endDate, fields, filters);
            case "interviews":
                return generateCustomInterviewsReport(csv, startDate, endDate, fields, filters);
            case "analytics":
                return generateCustomAnalyticsReport(csv, startDate, endDate, fields, filters);
            default:
                csv.append("Unknown report type: ").append(reportType).append("\n");
                break;
        }
        
        return csv.toString();
    }

    private String generateCustomApplicationsReport(StringBuilder csv, LocalDateTime startDate, LocalDateTime endDate, List<String> fields, Map<String, String> filters) {
        List<Application> applications = applicationRepository.findApplicationsSubmittedBetween(startDate, endDate);
        String filterStatus = filters.get("status");
        String filterKeyword = filters.get("keyword");
        String filterJobTitle = filters.get("jobTitle");
        if (filterStatus != null) {
            applications = applications.stream()
                .filter(a -> filterStatus.equals(a.getStatus().name()))
                .collect(Collectors.toList());
        }
        if (filterKeyword != null) {
            String kw = filterKeyword.toLowerCase();
            applications = applications.stream()
                .filter(a -> a.getApplicant().getFullName().toLowerCase().contains(kw) ||
                             (a.getJobTitle() != null && a.getJobTitle().toLowerCase().contains(kw)))
                .collect(Collectors.toList());
        }
        if (filterJobTitle != null) {
            applications = applications.stream()
                .filter(a -> filterJobTitle.equals(a.getJobTitle()))
                .collect(Collectors.toList());
        }
        
        for (var app : applications) {
            List<String> values = new ArrayList<>();
            for (String field : fields) {
                switch (field.toLowerCase()) {
                    case "id":
                        values.add(app.getId());
                        break;
                    case "applicant_name":
                        values.add(app.getApplicant().getFullName());
                        break;
                    case "email":
                        values.add(app.getApplicant().getEmail());
                        break;
                    case "job_title":
                        values.add(app.getJobTitle());
                        break;
                    case "status":
                        values.add(app.getStatus().name());
                        break;
                    case "rating":
                        values.add(app.getRating() != null ? String.valueOf(app.getRating()) : "");
                        break;
                    case "submitted_date":
                        values.add(app.getSubmittedAt().format(DateTimeFormatter.ISO_LOCAL_DATE));
                        break;
                    case "source":
                        values.add(app.getApplicant().getSource() != null ? app.getApplicant().getSource() : "");
                        break;
                    default:
                        values.add("");
                        break;
                }
            }
            csv.append(String.join(",", values)).append("\n");
        }
        
        return csv.toString();
    }

    private String generateCustomInterviewsReport(StringBuilder csv, LocalDateTime startDate, LocalDateTime endDate, List<String> fields, Map<String, String> filters) {
        List<Interview> interviews = interviewRepository.findByScheduledAtBetween(startDate, endDate);

        // Apply additional filters
        if (filters.get("interviewType") != null) {
            interviews = interviews.stream()
                .filter(i -> i.getInterviewType().name().equals(filters.get("interviewType")))
                .collect(Collectors.toList());
        }

        // Same gap as buildInterviewReportRows above: Interview.application is never populated by
        // DynamoInterviewRepository.toEntity, only applicationId is — this NullPointerException'd
        // on every real interview the moment "applicant_name" or "job_title" was requested.
        Set<String> applicationIds = interviews.stream()
                .map(Interview::getApplicationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Application> applicationsById = new HashMap<>();
        for (String applicationId : applicationIds) {
            applicationRepository.findById(applicationId).ifPresent(app -> applicationsById.put(applicationId, app));
        }
        Map<String, Applicant> fallbackApplicantsById = resolveFallbackApplicants(applicationsById.values());

        for (var interview : interviews) {
            Application application = interview.getApplicationId() != null
                    ? applicationsById.get(interview.getApplicationId())
                    : null;
            List<String> values = new ArrayList<>();
            for (String field : fields) {
                switch (field.toLowerCase()) {
                    case "id":
                        values.add(interview.getId());
                        break;
                    case "applicant_name":
                        values.add(resolveApplicantName(application, fallbackApplicantsById));
                        break;
                    case "job_title":
                        values.add(application != null ? application.getJobTitle() : "");
                        break;
                    case "interview_type":
                        values.add(interview.getInterviewType().name());
                        break;
                    case "status":
                        values.add(interview.getStatus().name());
                        break;
                    case "scheduled_date":
                        values.add(interview.getScheduledDate().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
                        break;
                    case "interviewer":
                        values.add(interview.getInterviewerName());
                        break;
                    case "rating":
                        values.add(interview.getRating() != null ? String.valueOf(interview.getRating()) : "");
                        break;
                    case "recommendation":
                        values.add(interview.getRecommendation() != null ? interview.getRecommendation().name() : "");
                        break;
                    default:
                        values.add("");
                        break;
                }
            }
            csv.append(String.join(",", values)).append("\n");
        }
        
        return csv.toString();
    }

    private String generateCustomAnalyticsReport(StringBuilder csv, LocalDateTime startDate, LocalDateTime endDate, List<String> fields, Map<String, String> filters) {
        Map<String, Object> analytics = performanceAnalyticsService.getRecruitmentMetrics();
        Map<String, Object> interviewAnalytics = performanceAnalyticsService.getInterviewPerformanceAnalytics();
        
        // Generate analytics summary based on selected fields
        for (String field : fields) {
            switch (field.toLowerCase()) {
                case "time_to_hire":
                    Map<String, Object> timeToHire = (Map<String, Object>) analytics.get("timeToHire");
                    csv.append("Time to Hire (avg),").append(timeToHire.get("averageDays")).append(" days\n");
                    break;
                case "conversion_rate":
                    Map<String, Object> conversionRates = (Map<String, Object>) analytics.get("conversionRates");
                    csv.append("Overall Conversion Rate,").append(conversionRates.get("overallConversion")).append("%\n");
                    break;
                case "interview_completion":
                    Map<String, Object> schedulingMetrics = (Map<String, Object>) interviewAnalytics.get("schedulingMetrics");
                    csv.append("Interview Completion Rate,").append(schedulingMetrics.get("completionRate")).append("%\n");
                    break;
            }
        }
        
        return csv.toString();
    }

    // Bulk Export Methods
    public byte[] generateBulkExportZip(List<String> reportTypes, LocalDateTime startDate, LocalDateTime endDate) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos);
        
        for (String reportType : reportTypes) {
            String filename;
            String content;
            
            switch (reportType.toLowerCase()) {
                case "applications":
                    filename = "applications_" + startDate.toLocalDate() + "_to_" + endDate.toLocalDate() + ".csv";
                    content = generateApplicationsCSV(startDate, endDate, null);
                    break;
                case "interviews":
                    filename = "interviews_" + startDate.toLocalDate() + "_to_" + endDate.toLocalDate() + ".csv";
                    content = generateInterviewsCSV(startDate, endDate);
                    break;
                case "performance":
                    filename = "performance_report_" + LocalDateTime.now().toLocalDate() + ".csv";
                    content = generatePerformanceReportCSV(startDate, endDate);
                    break;
                case "executive":
                    filename = "executive_summary_" + LocalDateTime.now().toLocalDate() + ".csv";
                    content = generateExecutiveSummaryCSV(startDate, endDate);
                    break;
                case "trends":
                    filename = "hiring_trends_" + LocalDateTime.now().toLocalDate() + ".csv";
                    content = generateHiringTrendsCSV();
                    break;
                default:
                    continue;
            }
            
            ZipEntry entry = new ZipEntry(filename);
            zos.putNextEntry(entry);
            zos.write(content.getBytes());
            zos.closeEntry();
        }
        
        zos.close();
        return baos.toByteArray();
    }

    // Report Scheduling Support
    public Map<String, Object> getAvailableReportTypes() {
        Map<String, Object> reportTypes = new HashMap<>();
        
        reportTypes.put("applications", Map.of(
            "name", "Applications Report",
            "description", "Detailed application data with filtering options",
            "fields", Arrays.asList("id", "applicant_name", "email", "job_title", "status", "rating", "submitted_date", "source")
        ));

        // Register #72: generateApplicantsCSV() already existed and works — it just had no entry
        // here, so the frontend (data-driven off this map) never had anything to call it with.
        reportTypes.put("applicants", Map.of(
            "name", "Applicants Report",
            "description", "Full applicant directory with contact and source details",
            "fields", Arrays.asList("id", "full_name", "email", "phone", "location", "experience", "skills", "source", "linkedin", "created_date")
        ));

        reportTypes.put("interviews", Map.of(
            "name", "Interviews Report",
            "description", "Interview records with legacy and structured per-question scores",
            "fields", Arrays.asList("id", "applicant_name", "job_title", "interview_type", "status", "scheduled_date",
                "interviewer", "rating", "technical_score", "communication_score", "cultural_score",
                "structured_technical", "structured_behavioural", "structured_motivational", "recommendation")
        ));
        
        reportTypes.put("performance", Map.of(
            "name", "Performance Analytics",
            "description", "KPIs and performance metrics summary",
            "fields", Arrays.asList("time_to_hire", "conversion_rate", "interview_completion")
        ));
        
        reportTypes.put("executive", Map.of(
            "name", "Executive Summary",
            "description", "High-level performance overview for executives",
            "fields", Arrays.asList("kpis", "efficiency", "recommendations", "trends")
        ));
        
        reportTypes.put("trends", Map.of(
            "name", "Hiring Trends",
            "description", "Temporal and departmental hiring patterns",
            "fields", Arrays.asList("monthly_trends", "department_patterns", "seasonal_analysis")
        ));
        
        return reportTypes;
    }

    /** Averages one numeric field of {@code InterviewFeedback} across every panelist who has
     *  submitted feedback for this interview, excluding any row that never answered it (never
     *  defaulting a missing value to zero, same discipline {@code ScoreCard} uses). {@code null}
     *  when no panelist has submitted feedback yet, or none of them answered this field. */
    private Double averageFeedbackScore(String interviewId, java.util.function.Function<InterviewFeedback, Integer> field) {
        List<Integer> values = interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc(interviewId).stream()
                .map(field)
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) return null;
        return values.stream().mapToInt(Integer::intValue).average().orElse(0);
    }
}
