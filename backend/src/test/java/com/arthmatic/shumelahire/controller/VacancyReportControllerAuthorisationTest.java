package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code @PreAuthorize} expressions on {@link VacancyReportController} — a Hiring
 * Manager is already shown the Shortlist Pack download on the job posting page with no
 * client-side role check, so the class-level default (which excludes them) meant the button was
 * visible but every click 403'd. The same spirit as {@code DelinquentRegisterControllerAuthorisationTest}.
 */
class VacancyReportControllerAuthorisationTest {

    // PR #430 added HIRING_MANAGER to downloadShortlistPackPdf's method-level @PreAuthorize alone
    // — the download still 403'd for a Hiring Manager in practice, because both URL configs below
    // run their /api/vacancy-reports/** rule BEFORE @PreAuthorize and that rule excluded
    // HIRING_MANAGER, silently overriding the method annotation (the same shape as issue #191 on
    // /api/shortlisting, see ShortlistingAuthorisationTest). These two tests are what that first
    // fix was missing.
    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    private java.util.Set<String> urlRuleRoles(String source, String pathPattern) {
        Matcher m = Pattern.compile(
                Pattern.quote("requestMatchers(new AntPathRequestMatcher(\"" + pathPattern + "\"))")
                        + "\\s*\\.hasAnyRole\\(([^)]*)\\)")
                .matcher(source);
        assertTrue(m.find(), "no " + pathPattern + " rule found in this config — did the path change?");
        return Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1)).results()
                .map(r -> r.group(1)).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("Both security configs' URL-level rule for /api/vacancy-reports/** admits HIRING_MANAGER")
    void urlRuleAdmitsHiringManager() throws IOException {
        for (Path config : CONFIGS) {
            assertTrue(urlRuleRoles(read(config), "/api/vacancy-reports/**").contains("HIRING_MANAGER"),
                    config.getFileName() + " excludes HIRING_MANAGER — the Shortlist Pack method "
                            + "override would be silently refused before it is ever consulted");
        }
    }

    private Method methodNamed(String methodName) {
        return Arrays.stream(VacancyReportController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method named " + methodName));
    }

    @Test
    @DisplayName("The class-level default excludes HIRING_MANAGER — the shortlist pack must override it, not rely on it")
    void classLevelDefaultExcludesHiringManager() {
        PreAuthorize classLevel = VacancyReportController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(classLevel);
        assertFalse(classLevel.value().contains("HIRING_MANAGER"),
                "if the class-level default ever admits HIRING_MANAGER, the method-level override below becomes redundant");
    }

    @Test
    @DisplayName("Shortlist pack download admits HIRING_MANAGER via its own override, alongside the usual roles")
    void shortlistPackAdmitsHiringManager() {
        Method method = methodNamed("downloadShortlistPackPdf");
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, "downloadShortlistPackPdf must carry its own @PreAuthorize override");

        String expression = annotation.value();
        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
    }

    @Test
    @DisplayName("The other report downloads are untouched — no method-level override, still governed by the class-level default that excludes HIRING_MANAGER")
    void otherReportsAreUnaffected() {
        assertNull(methodNamed("getVacancySummary").getAnnotation(PreAuthorize.class));
        assertNull(methodNamed("downloadVacancySummaryPdf").getAnnotation(PreAuthorize.class));
        assertNull(methodNamed("downloadResponseHandlingPdf").getAnnotation(PreAuthorize.class));
    }
}
