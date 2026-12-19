package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code @PreAuthorize} role sets on {@link PsychometricAssessmentController}: mutations
 * are ADMIN/HR_MANAGER/RECRUITER, reads additionally admit HIRING_MANAGER — the same split
 * {@code ConsentRequestController} already uses.
 */
class PsychometricAssessmentControllerAuthorisationTest {

    private String expressionOf(String methodName) {
        Method method = Arrays.stream(PsychometricAssessmentController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method named " + methodName));
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " must carry @PreAuthorize");
        return annotation.value();
    }

    private void assertMutationRoleSet(String methodName) {
        String expression = expressionOf(methodName);
        assertTrue(expression.contains("ADMIN"), methodName + " must admit ADMIN");
        assertTrue(expression.contains("HR_MANAGER"), methodName + " must admit HR_MANAGER");
        assertTrue(expression.contains("RECRUITER"), methodName + " must admit RECRUITER");
        assertTrue(expression.contains("HIRING_MANAGER") == false, methodName + " must not admit HIRING_MANAGER");
    }

    @Test
    @DisplayName("request/schedule/start/complete/cancel are all restricted to ADMIN/HR_MANAGER/RECRUITER")
    void mutationsAreRestricted() {
        assertMutationRoleSet("request");
        assertMutationRoleSet("schedule");
        assertMutationRoleSet("start");
        assertMutationRoleSet("complete");
        assertMutationRoleSet("cancel");
    }

    @Test
    @DisplayName("reading an application's assessments additionally admits HIRING_MANAGER")
    void readAdmitsHiringManager() {
        String expression = expressionOf("getForApplication");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
    }
}
