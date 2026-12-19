package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #17: upload is a compliance-dataset write and must stay narrower than the
 * check-read role set — pins the {@code @PreAuthorize} expressions actually written on
 * {@link DelinquentRegisterController}, the same spirit as
 * {@code ApplicantControllerAuthorisationTest}.
 */
class DelinquentRegisterControllerAuthorisationTest {

    private String expressionOf(String methodName) {
        Method method = Arrays.stream(DelinquentRegisterController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method named " + methodName));
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " must carry @PreAuthorize");
        return annotation.value();
    }

    @Test
    @DisplayName("Upload is restricted to ADMIN/HR_MANAGER only — narrower than the check-read role set")
    void uploadIsAdminAndHrManagerOnly() {
        String expression = expressionOf("upload");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER") == false, "upload must not admit RECRUITER");
        assertTrue(expression.contains("HIRING_MANAGER") == false, "upload must not admit HIRING_MANAGER");
    }

    @Test
    @DisplayName("Check admits the same broader role set background-check reads already use")
    void checkAdmitsBroaderRoleSet() {
        String expression = expressionOf("check");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
    }

    @Test
    @DisplayName("The ID-number pre-fill lookup admits the same broader role set as the check itself — not everyone who can read an application")
    void applicantIdNumberAdmitsSameRoleSetAsCheck() {
        String expression = expressionOf("applicantIdNumber");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
    }
}
