package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /api/job-templates/**} had no URL-level rule in {@code CognitoSecurityConfig} at all —
 * every request fell through to the generic {@code /api/** -> authenticated()} catch-all,
 * meaning any authenticated user of any role, not just the four
 * {@link JobAdTemplateController}'s own class-level {@code @PreAuthorize} names, could reach it.
 * Same consequence class as issue #191 (the URL rule runs first and can silently override or
 * bypass the annotation), just in the opposite direction — too permissive instead of too
 * restrictive. {@link SecurityConfig}'s equivalent rule existed but was separately missing
 * HIRING_MANAGER.
 */
class JobAdTemplateControllerAuthorisationTest {

    private static final Set<String> EXPECTED =
            Set.of("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR");

    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    private Set<String> urlRuleRoles(String source) {
        Matcher m = Pattern.compile(
                "requestMatchers\\(new AntPathRequestMatcher\\(\"/api/job-templates/\\*\\*\"\\)\\)\\s*\\.hasAnyRole\\(([^)]*)\\)")
                .matcher(source);
        assertTrue(m.find(), "no /api/job-templates/** rule found — without one, requests fall "
                + "through to the generic /api/** -> authenticated() rule, open to every role");
        return Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1)).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("The class-level annotation names exactly the roles that work with postings")
    void classLevelAnnotationMatchesExpectedRoles() {
        PreAuthorize classLevel = JobAdTemplateController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(classLevel);
        Set<String> roles = Pattern.compile("'([A-Z_]+)'").matcher(classLevel.value()).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
        assertEquals(EXPECTED, roles);
    }

    @Test
    @DisplayName("Both security configs now carry an explicit /api/job-templates/** rule matching the class annotation")
    void bothConfigsHaveTheExplicitRule() throws IOException {
        for (Path config : CONFIGS) {
            assertEquals(EXPECTED, urlRuleRoles(read(config)), config.getFileName().toString());
        }
    }
}
