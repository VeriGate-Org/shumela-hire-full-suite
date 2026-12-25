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
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #103: a Recruiter could not download the Interviews report at all — the class-level
 * default on {@link ReportingController} excludes RECRUITER (ADMIN/HR_MANAGER/EXECUTIVE/
 * HIRING_MANAGER only). Widened just the two interview-report endpoints, the same
 * narrow-or-widen-per-endpoint pattern {@code VacancyReportControllerAuthorisationTest} already
 * pins for {@link VacancyReportController}. Also confirms there is no {@code /api/reports/**} URL
 * rule in either security config that could silently override a method-level annotation (the
 * shape {@code VacancyReportControllerAuthorisationTest}'s own history warns about) — it falls
 * through to the generic {@code /api/**}.authenticated() catch-all, so the method-level
 * annotations here are the sole gate.
 */
class ReportingControllerAuthorisationTest {

    private static final List<Path> CONFIGS = List.of(
            Path.of("src/main/java/com/arthmatic/shumelahire/config/SecurityConfig.java"),
            Path.of("src/main/java/com/arthmatic/shumelahire/config/CognitoSecurityConfig.java"));

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    @Test
    @DisplayName("Neither security config has a specific /api/reports/** URL rule that could override the method-level annotations")
    void noUrlRuleOverridesReportsEndpoints() throws IOException {
        for (Path config : CONFIGS) {
            assertFalse(Pattern.compile("AntPathRequestMatcher\\(\"/api/reports").matcher(read(config)).find(),
                    config.getFileName() + " now has a /api/reports rule — check it doesn't exclude RECRUITER "
                            + "before relying on the method-level @PreAuthorize alone");
        }
    }

    private Method methodNamed(String methodName) {
        return Arrays.stream(ReportingController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method named " + methodName));
    }

    @Test
    @DisplayName("The class-level default excludes RECRUITER — the interview report endpoints must override it, not rely on it")
    void classLevelDefaultExcludesRecruiter() {
        PreAuthorize classLevel = ReportingController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(classLevel);
        assertFalse(classLevel.value().contains("RECRUITER"),
                "if the class-level default ever admits RECRUITER, the method-level overrides below become redundant");
    }

    @Test
    @DisplayName("Interviews CSV admits RECRUITER via its own override, alongside the usual roles")
    void interviewsCsvAdmitsRecruiter() {
        assertAdmitsRecruiterAndUsualRoles(methodNamed("exportInterviewsCSV"));
    }

    @Test
    @DisplayName("Interviews PDF admits RECRUITER via its own override, alongside the usual roles")
    void interviewsPdfAdmitsRecruiter() {
        assertAdmitsRecruiterAndUsualRoles(methodNamed("exportInterviewsPdf"));
    }

    private void assertAdmitsRecruiterAndUsualRoles(Method method) {
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, method.getName() + " must carry its own @PreAuthorize override");
        String expression = annotation.value();
        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
    }

    @Test
    @DisplayName("The other report downloads are untouched — still governed by the class-level default that excludes RECRUITER")
    void otherReportsAreUnaffected() {
        assertNull(methodNamed("exportApplicationsCSV").getAnnotation(PreAuthorize.class));
    }
}
