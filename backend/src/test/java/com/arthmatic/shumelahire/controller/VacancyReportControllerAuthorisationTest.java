package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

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
