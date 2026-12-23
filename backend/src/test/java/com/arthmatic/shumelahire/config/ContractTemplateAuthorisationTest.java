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
 * Pins the URL rule for the contract clause library to the role the controller intends — same
 * shape as {@code JobProfileAuthorisationTest}, guarding the same defect class: URL rules are
 * evaluated before {@code @PreAuthorize}, and {@code anyRequest().denyAll()} is the catch-all in
 * both security configs, so a brand-new path with no matching {@code requestMatchers} rule is
 * denied to everyone — including ADMIN — before the controller's own annotation ever runs.
 */
class ContractTemplateAuthorisationTest {

    private static final Path CONTROLLER =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/ContractTemplateController.java");
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    @Test
    @DisplayName("ContractTemplateController is annotated hasRole('ADMIN') at class level")
    void controllerIsAdminOnly() throws IOException {
        String controller = read(CONTROLLER);
        assertTrue(controller.contains("@PreAuthorize(\"hasRole('ADMIN')\")"),
                "expected a class-level @PreAuthorize(\"hasRole('ADMIN')\") — did the annotation move or change?");
    }

    @Test
    @DisplayName("both security configs grant /api/contract-templates/** to ADMIN only")
    void urlRuleMatchesTheControllerInBothConfigs() throws IOException {
        for (Path p : CONFIGS) {
            String source = read(p);
            Matcher m = Pattern.compile(
                    "requestMatchers\\(new AntPathRequestMatcher\\(\"/api/contract-templates/\\*\\*\"\\)\\)\\s*\\.hasRole\\(\"ADMIN\"\\)")
                    .matcher(source);
            assertTrue(m.find(), p.getFileName() + " is missing the /api/contract-templates/** -> ADMIN rule, "
                    + "or it no longer matches hasRole(\"ADMIN\") exactly");
        }
    }
}
