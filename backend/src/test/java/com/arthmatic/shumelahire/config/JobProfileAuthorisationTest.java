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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the URL rules for the job-profile library to the roles the controller intends — the same
 * shape as {@code AuditAuthorisationTest}, guarding the same defect class: URL rules are
 * evaluated before {@code @PreAuthorize}, so a divergence between the controller and either
 * security config is a silent 403, not a compile error.
 *
 * <p>Read from source rather than a running security context, because the failure guarded
 * against is a divergence between three files — a runtime test of one endpoint would pass while
 * the others quietly disagreed.</p>
 */
class JobProfileAuthorisationTest {

    private static final Set<String> LIFECYCLE_ROLES = Set.of("ADMIN", "HR_MANAGER");
    private static final Set<String> FULL_ROLE_SET =
            Set.of("ADMIN", "HR_MANAGER", "LINE_MANAGER", "HIRING_MANAGER", "RECRUITER", "EXECUTIVE");

    private static final Path CONTROLLER =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/JobProfileController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    private int ruleIndex(String source, String path) {
        Matcher m = Pattern.compile("requestMatchers\\(new AntPathRequestMatcher\\(\"" + Pattern.quote(path) + "\"")
                .matcher(source);
        return m.find() ? m.start() : -1;
    }

    private Set<String> ruleRoles(String source, String path) {
        int at = ruleIndex(source, path);
        assertTrue(at >= 0, "no rule found for " + path + " — did the path change?");
        String window = source.substring(at, Math.min(source.length(), at + 400));
        Matcher m = Pattern.compile("hasAnyRole\\(([^)]*)\\)").matcher(window);
        assertTrue(m.find(), "rule for " + path + " does not use hasAnyRole");
        return Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1)).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
    }

    /** Roles named on the @PreAuthorize immediately above the given method. */
    private Set<String> methodAnnotationRoles(String controller, String methodName) {
        int at = controller.indexOf(" " + methodName + "(");
        assertTrue(at >= 0, methodName + " not found — did the endpoint move?");
        String before = controller.substring(Math.max(0, at - 300), at);
        Matcher m = Pattern.compile("@PreAuthorize\\(\"hasAnyRole\\(([^)]*)\\)\"\\)").matcher(before);
        String last = null;
        while (m.find()) {
            last = m.group(1);
        }
        assertTrue(last != null, "no @PreAuthorize found on " + methodName);
        return Pattern.compile("'([A-Z_]+)'").matcher(last).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("archive/reactivate URL rules grant exactly the roles the controller declares")
    void lifecycleRulesMatchTheAnnotations() throws IOException {
        String controller = read(CONTROLLER);
        assertEquals(LIFECYCLE_ROLES, methodAnnotationRoles(controller, "archive"));
        assertEquals(LIFECYCLE_ROLES, methodAnnotationRoles(controller, "reactivate"));

        for (Path p : CONFIGS) {
            String source = read(p);
            assertEquals(LIFECYCLE_ROLES, ruleRoles(source, "/api/job-profiles/*/archive"),
                    p.getFileName() + " grants different roles for archive than the controller declares");
            assertEquals(LIFECYCLE_ROLES, ruleRoles(source, "/api/job-profiles/*/reactivate"),
                    p.getFileName() + " grants different roles for reactivate than the controller declares");
        }
    }

    @Test
    @DisplayName("the archive/reactivate rules precede the broad job-profiles rule, or they never apply")
    void lifecycleRulesAreEvaluatedFirst() throws IOException {
        for (Path p : CONFIGS) {
            String source = read(p);
            int archive = ruleIndex(source, "/api/job-profiles/*/archive");
            int reactivate = ruleIndex(source, "/api/job-profiles/*/reactivate");
            int broad = ruleIndex(source, "/api/job-profiles/**");

            assertTrue(archive >= 0 && reactivate >= 0 && broad >= 0,
                    p.getFileName() + " is missing one of the job-profiles rules");
            assertTrue(archive < broad && reactivate < broad,
                    p.getFileName() + " declares a lifecycle rule after the broad one — Spring takes "
                            + "the first match, so the narrower rule would be dead.");
        }
    }

    @Test
    @DisplayName("the broad rule is exactly the union of roles actually used under the path")
    void broadRuleStaysNoWiderThanNecessary() throws IOException {
        for (Path p : CONFIGS) {
            assertEquals(FULL_ROLE_SET, ruleRoles(read(p), "/api/job-profiles/**"),
                    p.getFileName() + ": the broad rule must stay exactly the union of roles used by "
                            + "create/list/get/edit/versions — widening it would silently loosen access "
                            + "for every endpoint under this path at once, and narrowing it would deny "
                            + "an endpoint its own @PreAuthorize already permits.");
        }
    }
}
