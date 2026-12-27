package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code @PreAuthorize} role sets on {@link PreferredCandidateSignOffController}: the
 * controller only admits roles broadly; the role actually permitted at the current stage is
 * enforced inside {@code PreferredCandidateSignOffService.assertMayDecide}.
 */
class PreferredCandidateSignOffControllerAuthorisationTest {

    private String expressionOf(String methodName) {
        Method method = Arrays.stream(PreferredCandidateSignOffController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method named " + methodName));
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " must carry @PreAuthorize");
        return annotation.value();
    }

    @Test
    @DisplayName("reading sign-off state admits ADMIN/HR_MANAGER/RECRUITER/HIRING_MANAGER/EXECUTIVE/HR_ADMINISTRATOR")
    void readIsBroadlyAdmitted() {
        String expression = expressionOf("getSignOffState");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
        assertTrue(expression.contains("HR_ADMINISTRATOR"));
    }

    @Test
    @DisplayName("starting sign-off is restricted to ADMIN/HR_MANAGER/RECRUITER — the same set that may mark a preferred candidate")
    void startIsRestricted() {
        String expression = expressionOf("startSignOff");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER") == false);
        assertTrue(expression.contains("EXECUTIVE") == false);
    }

    @Test
    @DisplayName("deciding admits ADMIN plus every stage role — narrowed further inside the service")
    void decideAdmitsEveryStageRole() {
        String expression = expressionOf("decide");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
    }

    @Test
    @DisplayName("reading eligible approvers admits the same broad read-role set as getSignOffState")
    void eligibleApproversIsBroadlyAdmitted() {
        String expression = expressionOf("eligibleApprovers");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
        assertTrue(expression.contains("HR_ADMINISTRATOR"));
    }

    @Test
    @DisplayName("reassigning admits ADMIN plus every stage role, same as deciding — narrowed further inside the service")
    void reassignAdmitsEveryStageRole() {
        String expression = expressionOf("reassign");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
    }
}
