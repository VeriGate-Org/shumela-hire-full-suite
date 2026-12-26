package com.arthmatic.shumelahire.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code @PreAuthorize} role sets on {@link CandidateComparisonController}: reading the
 * comparison additionally admits EXECUTIVE/HR_ADMINISTRATOR (read-only, same broad set
 * {@code RequisitionController}'s own read endpoints use), marking/clearing the preferred
 * candidate is restricted to the mutation role set.
 */
class CandidateComparisonControllerAuthorisationTest {

    private String expressionOf(String methodName) {
        Method method = Arrays.stream(CandidateComparisonController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No method named " + methodName));
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " must carry @PreAuthorize");
        return annotation.value();
    }

    @Test
    @DisplayName("reading the comparison admits ADMIN/HR_MANAGER/RECRUITER/HIRING_MANAGER/EXECUTIVE/HR_ADMINISTRATOR")
    void readIsBroadlyAdmitted() {
        String expression = expressionOf("getComparison");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
        assertTrue(expression.contains("HR_ADMINISTRATOR"));
    }

    @Test
    @DisplayName("downloading the comparison PDF admits the same broad read-role set as getComparison")
    void pdfDownloadIsBroadlyAdmitted() {
        String expression = expressionOf("downloadComparisonPdf");

        assertTrue(expression.contains("ADMIN"));
        assertTrue(expression.contains("HR_MANAGER"));
        assertTrue(expression.contains("RECRUITER"));
        assertTrue(expression.contains("HIRING_MANAGER"));
        assertTrue(expression.contains("EXECUTIVE"));
        assertTrue(expression.contains("HR_ADMINISTRATOR"));
    }

    @Test
    @DisplayName("marking and clearing the preferred candidate are restricted to ADMIN/HR_MANAGER/RECRUITER/HIRING_MANAGER")
    void mutationsAreRestricted() {
        for (String methodName : new String[] {"markPreferred", "clearPreferred"}) {
            String expression = expressionOf(methodName);
            assertTrue(expression.contains("ADMIN"), methodName + " must admit ADMIN");
            assertTrue(expression.contains("HR_MANAGER"), methodName + " must admit HR_MANAGER");
            assertTrue(expression.contains("RECRUITER"), methodName + " must admit RECRUITER");
            assertTrue(expression.contains("HIRING_MANAGER"), methodName + " must admit HIRING_MANAGER");
            assertTrue(expression.contains("EXECUTIVE") == false, methodName + " must not admit EXECUTIVE");
        }
    }
}
