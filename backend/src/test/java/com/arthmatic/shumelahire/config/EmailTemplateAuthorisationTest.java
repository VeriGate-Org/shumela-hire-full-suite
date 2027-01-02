package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the URL rule for the email template library to the roles the controller intends — same
 * shape as {@code ContractTemplateAuthorisationTest}, guarding the same defect class: URL rules
 * are evaluated before {@code @PreAuthorize}, and {@code anyRequest().denyAll()} is the catch-all
 * in both security configs, so a brand-new path with no matching {@code requestMatchers} rule is
 * denied to everyone — including ADMIN and HR_MANAGER — before the controller's own annotation
 * ever runs.
 *
 * <p>Checks both config files explicitly rather than assuming they agree: the sibling
 * {@code document-templates} feature has its URL rule in {@code SecurityConfig.java} only, not
 * {@code CognitoSecurityConfig.java} — not a live hole today because of the shared
 * {@code /api/**}{@code .authenticated()} fallthrough, but exactly the drift this test exists to
 * catch before it becomes one.
 */
class EmailTemplateAuthorisationTest {

    private static final Path CONTROLLER =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/EmailTemplateController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    @Test
    @DisplayName("EmailTemplateController is annotated hasAnyRole('ADMIN', 'HR_MANAGER') at class level")
    void controllerAdmitsAdminAndHrManager() throws IOException {
        String controller = read(CONTROLLER);
        assertTrue(controller.contains("@PreAuthorize(\"hasAnyRole('ADMIN', 'HR_MANAGER')\")"),
                "expected a class-level @PreAuthorize(\"hasAnyRole('ADMIN', 'HR_MANAGER')\") — "
                        + "did the annotation move or change?");
    }

    @Test
    @DisplayName("both security configs grant /api/email-templates/** to ADMIN and HR_MANAGER")
    void urlRuleMatchesTheControllerInBothConfigs() throws IOException {
        for (Path p : CONFIGS) {
            String source = read(p);
            Matcher m = Pattern.compile(
                    "requestMatchers\\(new AntPathRequestMatcher\\(\"/api/email-templates/\\*\\*\"\\)\\)\\s*"
                            + "\\.hasAnyRole\\(\"ADMIN\",\\s*\"HR_MANAGER\"\\)")
                    .matcher(source);
            assertTrue(m.find(), p.getFileName() + " is missing the /api/email-templates/** -> "
                    + "ADMIN+HR_MANAGER rule, or it no longer matches exactly");
        }
    }
}
