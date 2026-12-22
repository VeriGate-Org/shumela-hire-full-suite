package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A recruiter raises requisitions, so they must get through both layers that guard them.
 *
 * <p>RECRUITER was missing from the {@code /api/requisitions/**} URL rule in both security configs
 * and from every {@code @PreAuthorize} on {@code RequisitionController}. The menu item was hidden
 * too, so a recruiter could not raise a requisition at all. Because the URL rule runs first,
 * changing only the annotations would still give them a 403. The same failure is described in
 * {@link AuditAuthorisationTest}.
 *
 * <p>Raising a requisition does not include approving it: approve, reject and delete stay with the
 * approving roles, so whoever raises a requisition cannot approve it.
 */
class RequisitionAuthorisationTest {

    private static final Path CONTROLLER =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/RequisitionController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    /** The endpoints a recruiter needs to raise a requisition and take it through to approval. */
    private static final List<String> RAISING = List.of(
            "list", "getById", "summary", "kpiSummary", "getRouting", "create", "update",
            "attachJobProfile", "getJobProfile", "submit", "markFilled", "resend",
            "eligibleApprovers", "assignedRecruiters", "forward",
            "teamCandidates", "team", "updateTeam");

    /** The decisions that must stay out of the hands of whoever raised the requisition. */
    private static final List<String> DECIDING = List.of("approve", "reject", "delete");

    private int ruleIndex(String source, String path) {
        Matcher m = Pattern.compile("requestMatchers\\(new AntPathRequestMatcher\\(\"" + Pattern.quote(path) + "\"")
                .matcher(source);
        return m.find() ? m.start() : -1;
    }

    private Set<String> ruleRoles(String source, String path) {
        int at = ruleIndex(source, path);
        assertTrue(at >= 0, "no rule found for " + path);
        Matcher m = Pattern.compile("hasAnyRole\\(([^)]*)\\)").matcher(source.substring(at, Math.min(source.length(), at + 400)));
        assertTrue(m.find(), "rule for " + path + " does not use hasAnyRole");
        return Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1)).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
    }

    /** Roles on the @PreAuthorize directly above {@code public ... methodName(}. */
    private Set<String> annotationRoles(String controller, String methodName) {
        Matcher sig = Pattern.compile("public [^;{]*?\\b" + Pattern.quote(methodName) + "\\(").matcher(controller);
        assertTrue(sig.find(), methodName + " not found on RequisitionController");
        String before = controller.substring(0, sig.start());
        int ann = before.lastIndexOf("@PreAuthorize(");
        assertTrue(ann >= 0, "no @PreAuthorize above " + methodName);
        String annotation = before.substring(ann, before.indexOf(')', ann) + 1);
        return Pattern.compile("'([A-Z_]+)'").matcher(annotation).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("The URL rule lets a recruiter reach the requisition endpoints")
    void urlRuleAdmitsRecruiter() throws IOException {
        for (Path p : CONFIGS) {
            assertTrue(ruleRoles(Files.readString(p), "/api/requisitions/**").contains("RECRUITER"),
                    p.getFileName() + " refuses RECRUITER on /api/requisitions/** before the controller is consulted");
        }
    }

    @Test
    @DisplayName("A recruiter can raise, edit and submit a requisition")
    void recruiterCanRaise() throws IOException {
        String controller = Files.readString(CONTROLLER);
        for (String method : RAISING) {
            assertTrue(annotationRoles(controller, method).contains("RECRUITER"),
                    method + " does not admit RECRUITER, so a recruiter cannot raise or progress a requisition");
        }
    }

    @Test
    @DisplayName("A recruiter still cannot approve, reject or delete a requisition")
    void recruiterCannotDecide() throws IOException {
        String controller = Files.readString(CONTROLLER);
        for (String method : DECIDING) {
            assertFalse(annotationRoles(controller, method).contains("RECRUITER"),
                    method + " admits RECRUITER: whoever raises a requisition must not be able to approve it");
            assertFalse(annotationRoles(controller, method).contains("EXECUTIVE"),
                    method + " admits EXECUTIVE: Executives approve nothing");
        }
        for (Path p : CONFIGS) {
            String source = Files.readString(p);
            for (String path : List.of("/api/requisitions/*/approve", "/api/requisitions/*/reject")) {
                assertEquals(Set.of("ADMIN", "HR_MANAGER"), ruleRoles(source, path),
                        p.getFileName() + ": " + path + " must stay with the approving roles");
                assertTrue(ruleIndex(source, path) < ruleIndex(source, "/api/requisitions/**"),
                        p.getFileName() + ": " + path + " is declared after the broad rule, so the broad rule wins");
            }
        }
    }

    @Test
    @DisplayName("An Executive can read requisitions but not raise, change, resend or forward one")
    void executiveOnlyReads() throws IOException {
        String controller = Files.readString(CONTROLLER);
        assertTrue(annotationRoles(controller, "getById").contains("EXECUTIVE"));
        for (String method : List.of("create", "update", "attachJobProfile", "submit", "markFilled",
                "resend", "forward", "updateTeam")) {
            assertFalse(annotationRoles(controller, method).contains("EXECUTIVE"), method);
        }
        for (Path p : CONFIGS) {
            String source = Files.readString(p);
            int viewOnly = source.indexOf(".requestMatchers(new ViewOnlyRoleMatcher()).denyAll()");
            assertTrue(viewOnly > 0 && viewOnly < source.indexOf(".requestMatchers(new AntPathRequestMatcher("),
                    p.getFileName() + ": the view-only rule must come before every other rule");
        }
    }

    @Test
    @DisplayName("Verification requirements: HR at any status, a recruiter while drafting, nobody else")
    void verificationRequirementsRoles() throws IOException {
        // RECRUITER is admitted here, but RequisitionService confines it to DRAFT; see
        // RequisitionVerificationRequirementsTest.recruiterCannotChangeRequirementsAfterSubmission.
        assertEquals(Set.of("ADMIN", "HR_MANAGER", "RECRUITER"),
                annotationRoles(Files.readString(CONTROLLER), "updateVerificationRequirements"));
    }
}
