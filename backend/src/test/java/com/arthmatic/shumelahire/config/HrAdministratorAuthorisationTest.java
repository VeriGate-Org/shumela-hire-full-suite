package com.arthmatic.shumelahire.config;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.security.RequisitionAccess;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Everything an HR Administrator may change, listed.
 *
 * <p>The role supports talent acquisition: postings, interview scheduling, checks, offer packs and
 * onboarding. It decides nothing about a candidate, approves nothing, raises no requisition and
 * reads no employee record. A new write for the role has to be added here on purpose.
 */
class HrAdministratorAuthorisationTest {

    private static final String ROLE = "HR_ADMINISTRATOR";
    private static final Path CONTROLLERS = Path.of("src/main/java/com/arthmatic/shumelahire/controller");
    private static final Pattern MAPPING = Pattern.compile("@(Get|Post|Put|Patch|Delete)Mapping\\b");
    private static final Pattern METHOD = Pattern.compile("^    public [^;{=]*?\\b(\\w+)\\(", Pattern.MULTILINE);

    private static final Set<String> WRITES = Set.of(
            // Job postings: prepare and advertise. Approve, publish, close and delete are not here.
            "JobPostingController.submitFromRequisition", "JobPostingController.createJobPosting",
            "JobPostingController.updateJobPosting", "JobPostingController.submitForApproval",
            "JobBoardController.createPosting", "JobBoardController.batchPost",
            "JobBoardController.syncPosting", "JobBoardController.removePosting",
            "LinkedInSocialController.createPost",
            "JobAdTemplateController.createTemplate", "JobAdTemplateController.updateTemplate",
            "JobAdTemplateController.deleteTemplate", "JobAdTemplateController.duplicateTemplate",
            "JobAdTemplateController.generateDraft",
            "ScreeningController.createQuestion", "ScreeningController.updateQuestion",
            // Interviews: schedule. Starting, completing and scoring are not here.
            "InterviewController.createInterview", "InterviewController.scheduleInterview",
            "InterviewController.updateInterview", "InterviewController.rescheduleInterview",
            "InterviewController.cancelInterview", "InterviewController.postponeInterview",
            "InterviewController.markReminderSent", "InterviewController.requestFeedback",
            // Register #131: recording that a candidate did not attend. Consistent with this role
            // keeping every other scheduling write — chasing attendance on a booking it made is the
            // same job. It records the fact only; ending the candidacy is a rejection, which this
            // role still cannot do (stage and status belong to the recruiter).
            "InterviewController.markNoShow",
            // Register #90: build and maintain the panel's question sets. Scoring is not here.
            "InterviewQuestionBankController.createSet", "InterviewQuestionBankController.addQuestion",
            "InterviewQuestionBankController.removeQuestion", "InterviewQuestionBankController.importAiSuggestions",
            // Register #118: raising and withdrawing a reschedule request. Redundant for this role
            // in practice — it can reschedule directly — but the request is open to the
            // coordinating roles on purpose, so a clash spotted by a coordinator lands in the same
            // queue instead of being moved silently. Accepting and declining are NOT here: those
            // carry their own narrower rule on RescheduleRequestController.
            "RescheduleRequestController.request", "RescheduleRequestController.withdraw",
            "DocumentLibraryController.upload",
            // Checks and the consent they need.
            "BackgroundCheckController.initiateCheck", "BackgroundCheckController.cancelCheck",
            "DelinquentRegisterController.check",
            "ReferenceCheckController.requestReferenceCheck", "ReferenceCheckController.completeByPhone",
            "ConsentRequestController.requestConsent", "ConsentRequestController.flagForManualHandling",
            "ConsentRequestController.sendForSignature", "ConsentRequestController.recordManualCompletion",
            // Offers: prepare, submit, send. Approve, reject, amend and withdraw are not here.
            "OfferController.createOffer", "OfferController.updateOffer", "OfferController.submitForApproval",
            "OfferController.sendOffer", "OfferController.createNewVersion",
            "ESignatureController.sendForSignature",
            // Onboarding, for new starters.
            "OnboardingController.createEmployee", "OnboardingController.createChecklist",
            "OnboardingController.createTemplate", "OnboardingController.updateTemplate",
            "OnboardingController.deleteTemplate", "OnboardingController.updateChecklistItem",
            // A POST only because it takes a list of ids; it changes nothing.
            "ApplicationController.bulkDownloadApplicationDocuments",
            // Register #140: this role gets the same internal-mobility self-apply reach as every
            // other staff role — submitting for themselves, withdrawing their own submission.
            "ApplicationController.submitApplication", "ApplicationController.withdrawApplication");

    /** Endpoints that name the role, on the method or through a class rule the method inherits. */
    private Set<String> admitted(boolean writesOnly) throws IOException {
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(CONTROLLERS)) {
            for (Path file : files.filter(f -> f.toString().endsWith("Controller.java")).toList()) {
                String source = Files.readString(file).replace("\r\n", "\n");
                int body = source.indexOf("\npublic class ");
                if (body < 0) continue;
                boolean classAdmits = lastRule(source.substring(0, body)).contains("'" + ROLE + "'");
                String name = file.getFileName().toString().replace(".java", "");
                int from = body;
                Matcher method = METHOD.matcher(source);
                method.region(body, source.length());
                while (method.find()) {
                    String above = source.substring(from, method.start());
                    above = above.substring(above.lastIndexOf("\n    }\n") + 1);
                    from = method.end();
                    Matcher mapping = MAPPING.matcher(above);
                    if (!mapping.find()) continue;
                    if (writesOnly && mapping.group(1).equals("Get")) continue;
                    String own = lastRule(above);
                    if (own.isEmpty() ? classAdmits : own.contains("'" + ROLE + "'")) {
                        found.add(name + "." + method.group(1));
                    }
                }
            }
        }
        return found;
    }

    private String lastRule(String text) {
        int at = text.lastIndexOf("@PreAuthorize(");
        return at < 0 ? "" : text.substring(at);
    }

    @Test
    @DisplayName("The role can make exactly these changes")
    void exactlyTheseWrites() throws IOException {
        assertEquals(new TreeSet<>(WRITES), admitted(true));
    }

    @Test
    @DisplayName("The role reaches no employee, payroll, reporting or administration endpoint")
    void noEmployeeOrAdministrationAccess() throws IOException {
        for (String endpoint : admitted(false)) {
            assertFalse(endpoint.matches("(Employee|SapPayroll|Admin|Reporting|ReportExport|Analytics|"
                    + "SalaryRecommendation|AuditLog|Department|CompanyDocument)\\w*\\..*"), endpoint);
        }
    }

    @Test
    @DisplayName("Both security configs admit the role on the same paths, and never to approve")
    void urlRulesAgree() throws IOException {
        Pattern rule = Pattern.compile(
                "AntPathRequestMatcher\\(\"([^\"]+)\"[^)]*\\)\\)\\s*\\.hasAnyRole\\(([^)]*)\\)");
        List<Set<String>> perConfig = Stream.of("SecurityConfig", "CognitoSecurityConfig").map(name -> {
            Set<String> paths = new TreeSet<>();
            try {
                Matcher m = rule.matcher(Files.readString(
                        Path.of("src/main/java/com/arthmatic/shumelahire/config/" + name + ".java")));
                while (m.find()) if (m.group(2).contains("\"" + ROLE + "\"")) paths.add(m.group(1));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return paths;
        }).toList();

        assertEquals(perConfig.get(0), perConfig.get(1));
        assertTrue(perConfig.get(0).contains("/api/offers/**"));
        // Register #139: reading the tenant's reference lists. The role fills in the forms these
        // lists feed — scheduling interviews, preparing postings and offer packs — so it needs the
        // grades and locations. It cannot edit them: the write endpoints on
        // ReferenceValueController narrow to ADMIN/HR_MANAGER, which keeps the role's rule intact
        // that it configures nothing and decides nothing about a candidate.
        assertTrue(perConfig.get(0).contains("/api/reference-lists/**"));
        assertFalse(perConfig.get(0).stream().anyMatch(p -> p.contains("approve") || p.contains("admin")));
    }

    @Test
    @DisplayName("A requisition is readable once approved, not before")
    void onlyApprovedRequisitions() {
        Authentication hrAdministrator = new TestingAuthenticationToken("a", null, "ROLE_HR_ADMINISTRATOR", "ROLE_USER");
        Authentication recruiterToo = new TestingAuthenticationToken("b", null, "ROLE_HR_ADMINISTRATOR", "ROLE_RECRUITER");
        Requisition pending = new Requisition();
        pending.setStatus(Requisition.RequisitionStatus.PENDING_HR_APPROVAL);
        Requisition approved = new Requisition();
        approved.setStatus(Requisition.RequisitionStatus.APPROVED);

        assertFalse(RequisitionAccess.mayRead(hrAdministrator, pending));
        assertTrue(RequisitionAccess.mayRead(hrAdministrator, approved));
        assertTrue(RequisitionAccess.mayRead(recruiterToo, pending));
    }

    @Test
    @DisplayName("It is not the Administrator role, and ranks below everyone it supports")
    void isNotAdministrator() {
        assertEquals("HR Administrator", User.Role.HR_ADMINISTRATOR.getDisplayName());
        assertTrue(User.Role.HR_ADMINISTRATOR.getPriority() < User.Role.RECRUITER.getPriority());
    }
}
