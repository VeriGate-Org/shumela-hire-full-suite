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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Who may ask for an interview to be moved, and who may actually move it — register #118.
 *
 * <p>The split is the whole point of the feature: an interviewer raises a request because they
 * must not reschedule, and accepting one reschedules. If the actioning endpoints ever admitted
 * INTERVIEWER the restriction would be decorative.
 */
class RescheduleRequestAuthorisationTest {

    private static final Path CONTROLLER = Path.of(
            "src/main/java/com/arthmatic/shumelahire/controller/RescheduleRequestController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String controller() throws IOException {
        return Files.readString(CONTROLLER).replace("\r\n", "\n");
    }

    /** The rule guarding a method, or the class rule when it has none of its own. */
    private String ruleFor(String source, String methodName) {
        int at = source.indexOf(" " + methodName + "(");
        assertTrue(at > 0, methodName + " not found");
        // Bounded to the class body: the first method in a class has no preceding method to stop
        // at, and would otherwise pick up the class-level annotation and report itself guarded.
        int classBody = source.indexOf("public class ");
        String before = source.substring(classBody, at);
        int block = before.lastIndexOf("\n    }\n");
        String window = block < 0 ? before : before.substring(block);
        int rule = window.lastIndexOf("@PreAuthorize(");
        if (rule < 0) {
            return "CLASS";
        }
        return window.substring(rule);
    }

    @Test
    @DisplayName("Actioning a request is closed to interviewers; raising and withdrawing are not")
    void onlyCoordinatorsDecide() throws IOException {
        String source = controller();

        for (String actioning : List.of("pending", "accept", "decline")) {
            String rule = ruleFor(source, actioning);
            assertFalse("CLASS".equals(rule), actioning + " must not fall back to the class rule");
            assertFalse(rule.contains("'INTERVIEWER'"),
                    actioning + " admits INTERVIEWER, which defeats the restriction it exists for: " + rule);
        }

        // Raising and withdrawing are the interviewer's own, so they inherit the wider class rule.
        assertEquals("CLASS", ruleFor(source, "request"));
        assertEquals("CLASS", ruleFor(source, "withdraw"));
        assertTrue(Files.readString(CONTROLLER).contains("'INTERVIEWER'"),
                "the class rule must admit INTERVIEWER, or they cannot raise a request at all");
    }

    @Test
    @DisplayName("Both URL configs admit the path, or every annotation below is unreachable")
    void urlRulesAgreeAndExist() throws IOException {
        // anyRequest().denyAll() closes this stack, so a path with no rule is a 403 whatever the
        // method-level annotation says.
        Pattern rule = Pattern.compile(
                "AntPathRequestMatcher\\(\"(/api/reschedule-requests/\\*\\*)\"[^)]*\\)\\)\\s*\\.hasAnyRole\\(([^)]*)\\)");

        List<Set<String>> perConfig = CONFIGS.stream().map(path -> {
            Set<String> roles = new TreeSet<>();
            try {
                Matcher m = rule.matcher(Files.readString(path));
                assertTrue(m.find(), "no URL rule for /api/reschedule-requests/** in " + path.getFileName());
                for (String role : m.group(2).split(",")) {
                    roles.add(role.trim().replace("\"", ""));
                }
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return roles;
        }).toList();

        assertEquals(perConfig.get(0), perConfig.get(1), "the two security configs disagree");
        assertTrue(perConfig.get(0).contains("INTERVIEWER"),
                "INTERVIEWER must reach the path to raise and withdraw their own requests");
        assertFalse(perConfig.get(0).contains("APPLICANT"), "candidates have no business here");
    }
}
