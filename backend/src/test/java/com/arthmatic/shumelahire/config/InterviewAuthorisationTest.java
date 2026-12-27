package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the two {@code /api/interviews} URL rules against the controller they front.
 *
 * <p>A candidate could not load their own interview data. The self-service path
 * {@code /api/interviews/application/**} admitted {@code APPLICANT} but not {@code EMPLOYEE}, so an
 * employee applying for an internal vacancy silently got an empty list — {@code ApplicantDashboard}
 * catches the 403 and renders nothing.
 *
 * <p><b>Only the narrow rule was widened.</b> The catch-all still excludes candidates entirely, so
 * the URL layer remains a real second gate rather than a formality leaning on annotations. That
 * matters here more than usual: {@code InterviewController} carries a single class-level
 * {@code @PreAuthorize}, and a method-level one <em>replaces</em> it, so a future method-level
 * annotation on any other endpoint would silently drop the class-level restriction. The URL rule is
 * what would still refuse a candidate if that happened.
 */
class InterviewAuthorisationTest {

    private static final Path CONTROLLER =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/InterviewController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    private Set<String> urlRuleRoles(String source, String path) {
        Matcher m = Pattern.compile(
                "requestMatchers\\(new AntPathRequestMatcher\\(\"" + Pattern.quote(path)
                        + "\"\\)\\)\\s*\\.hasAnyRole\\(([^)]*)\\)")
                .matcher(source);
        assertTrue(m.find(), "no " + path + " rule found — did the path change?");
        return Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1)).results()
                .map(r -> r.group(1)).collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    @DisplayName("Both security configs grant interviews to the same roles")
    void urlRulesAgreeWithEachOther() throws IOException {
        for (String path : List.of("/api/interviews/application/**", "/api/interviews/**")) {
            Set<String> first = urlRuleRoles(read(CONFIGS.get(0)), path);
            for (Path p : CONFIGS) {
                assertEquals(first, urlRuleRoles(read(p), path),
                        p.getFileName() + " grants a different set for " + path);
            }
        }
    }

    @Test
    @DisplayName("A candidate can reach their own application's interviews")
    void selfServicePathAdmitsCandidates() {
        Set<String> roles;
        try {
            roles = urlRuleRoles(read(CONFIGS.get(0)), "/api/interviews/application/**");
        } catch (IOException e) {
            throw new AssertionError(e);
        }

        // EMPLOYEE was the one missing. An employee applying internally is a candidate like any
        // other, and the dashboard swallowed the 403 rather than showing it.
        assertTrue(roles.contains("APPLICANT"), roles.toString());
        assertTrue(roles.contains("EMPLOYEE"), roles.toString());
    }

    @Test
    @DisplayName("The catch-all still refuses candidates, so the URL layer stays a real gate")
    void catchAllStaysClosedToCandidates() throws IOException {
        Set<String> roles = urlRuleRoles(read(CONFIGS.get(0)), "/api/interviews/**");

        assertFalse(roles.contains("APPLICANT"), roles.toString());
        assertFalse(roles.contains("EMPLOYEE"), roles.toString());
    }

    @Test
    @DisplayName("An interviewer cannot move, cancel or postpone an interview, but keeps editing it")
    void interviewerCannotChangeTheBooking() throws IOException {
        String source = read(CONTROLLER);

        // Counting overrides proves somebody reviewed a rule; it does not prove the rule says what
        // register #118 asked for. These three each email the candidate in IDC's name.
        for (String method : List.of("rescheduleInterview", "cancelInterview", "postponeInterview")) {
            String rule = ruleAbove(source, method);
            assertFalse(rule.isEmpty(), method + " has no method-level rule, so it inherits one admitting INTERVIEWER");
            assertFalse(rule.contains("'INTERVIEWER'"), method + " still admits INTERVIEWER: " + rule);
            assertTrue(rule.contains("'HR_ADMINISTRATOR'"), method + " must keep HR_ADMINISTRATOR, which schedules");
        }

        // The counterweight: an interviewer keeps their own prep material. Removing this too would
        // be a different decision from the one taken, and would show up here.
        assertTrue(ruleAbove(source, "updateInterview").isEmpty(),
                "updateInterview should still inherit the class rule, which admits INTERVIEWER");
    }

    /** The @PreAuthorize immediately above a method, or empty when it inherits the class rule. */
    private String ruleAbove(String source, String methodName) {
        int at = source.indexOf(" " + methodName + "(");
        if (at < 0) return "";
        String before = source.substring(0, at);
        int block = before.lastIndexOf("\n    }\n");
        String window = block < 0 ? before : before.substring(block);
        int rule = window.lastIndexOf("@PreAuthorize(");
        if (rule < 0) return "";
        return window.substring(rule, window.indexOf(")\n", rule) + 1);
    }

    @Test
    @DisplayName("Only the known, reviewed method-level overrides exist, and neither opens the door to candidates")
    void onlyKnownEndpointsOverrideTheClassRule() throws IOException {
        String source = read(CONTROLLER);

        // A method-level @PreAuthorize replaces the class-level one. Each time a new one appears,
        // this fails and somebody has to decide whether that endpoint should still be refusing
        // candidates — the tripwire this test exists for. getMyUpcomingInterviews ("mine", the
        // additive Hiring Manager dashboard view) is the second; reviewed here and confirmed to
        // narrow access, never widen it, the same as the original by-application read. The other five
        // (start, complete, submit and delete feedback, delete) leave out HR_ADMINISTRATOR, who
        // schedules interviews but does not conduct or score them.
        // Register #90 adds two more: assignPanelMember/removePanelMember (ADMIN, HR_MANAGER,
        // RECRUITER) — panel management is a scheduling-adjacent action, the same role set that
        // already schedules/edits interviews elsewhere on this controller, and HR_ADMINISTRATOR is
        // excluded for the same reason as the five above. assignQuestionSet mirrors that same
        // scheduling-adjacent role set. submitQuestionScores adds HIRING_MANAGER and INTERVIEWER —
        // the people who actually sit on the panel and score the candidate — and excludes
        // HR_ADMINISTRATOR for the same reason as the rest of this group. requestFeedback is the
        // twelfth, and the only one so far that narrows by removing INTERVIEWER rather than
        // HR_ADMINISTRATOR: chasing asks the panel for an outstanding write-up, and an interviewer
        // is who gets asked, not who asks. It still refuses candidates, like every other override
        // here.
        // Register #118 adds three: reschedule, cancel and postpone. Like requestFeedback they
        // narrow by removing INTERVIEWER, and for a sharper reason — each one emails the candidate
        // in IDC's name, so an interviewer moving or unbooking an interview is not an internal
        // edit. updateInterview is deliberately NOT among them: title, agenda and instructions are
        // the interviewer's own prep material. HR_ADMINISTRATOR keeps all three, as scheduling is
        // its job, so HrAdministratorAuthorisationTest's set is unchanged.
        // Register #131 adds the sixteenth: markNoShow. It is the first override since #118 to
        // *widen* rather than narrow — INTERVIEWER is admitted, where reschedule/cancel/postpone
        // deliberately removed them. Reviewed on that basis and kept: those three change the booking
        // the candidate was given and email them in IDC's name, whereas recording that nobody turned
        // up is an observation by the person who sat in the empty room, which is the same sort of act
        // as filing feedback — something interviewers already do. The deciding half, ending the
        // candidacy, is a rejection and stays on the application routes where it already lives.
        long methodLevel = source.lines().filter(l -> l.startsWith("    @PreAuthorize")).count();
        assertEquals(16, methodLevel,
                "a new method-level @PreAuthorize silently drops the class-level restriction — "
                        + "review it the same way the existing ones were, then bump this count");

        assertTrue(source.contains("@PreAuthorize(\"hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', "
                        + "'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')\")\npublic class InterviewController"),
                "the class-level rule is what keeps every other endpoint closed to candidates");
        assertTrue(source.contains("@applicantAccess.ownsApplication(authentication, #applicationId)"),
                "the by-application read must check that the application is the caller's own");

        assertTrue(source.contains("@PreAuthorize(\"hasAnyRole('HIRING_MANAGER', 'ADMIN')\")"),
                "getMyUpcomingInterviews's own override must be present and exactly this narrow");
        assertFalse(source.contains("'APPLICANT'") , "no override on this controller may admit a candidate "
                + "except the reviewed by-application read above");
    }
}
