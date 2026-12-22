package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.entity.ReferenceCheckStatus;
import com.arthmatic.shumelahire.service.ReferenceCheckService;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Confirms the public, unauthenticated endpoint never leaks more than name/role/questions, and
 * treats not-found, expired and already-completed tokens identically (a 404, never a detail about
 * which case applied).
 */
@ExtendWith(MockitoExtension.class)
class PublicReferenceCheckControllerTest {

    @Mock
    private ReferenceCheckService referenceCheckService;

    private PublicReferenceCheckController controller;

    private ReferenceCheck referenceCheckFor(String applicantEmail, String applicantPhone) {
        Applicant applicant = new Applicant();
        applicant.setName("Lerato");
        applicant.setSurname("Dlamini");
        applicant.setEmail(applicantEmail);
        applicant.setPhone(applicantPhone);

        Application application = new Application();
        application.setJobTitle("Project Manager");
        application.setApplicant(applicant);

        ReferenceCheck rc = new ReferenceCheck();
        rc.setId("rc-1");
        rc.setApplication(application);
        rc.setRefereeName("Jane Referee");
        rc.setStatus(ReferenceCheckStatus.SENT);
        return rc;
    }

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        controller = new PublicReferenceCheckController(referenceCheckService);
    }

    @Test
    @DisplayName("GET by a valid token returns only candidate name, job title, referee name and the question list")
    void getByToken_returnsOnlyWhatRefereeNeeds() {
        when(referenceCheckService.findUsableByToken("tok-valid"))
                .thenReturn(Optional.of(referenceCheckFor("lerato@example.com", "+27000000000")));
        when(referenceCheckService.resolveDisplayInfo(any()))
                .thenReturn(new ReferenceCheckService.ReferenceCheckDisplayInfo("Lerato Dlamini", "Project Manager"));
        when(referenceCheckService.currentQuestions())
                .thenReturn(List.of("How long have you known them?", "Would you re-employ them?"));

        ResponseEntity<?> response = controller.getByToken("tok-valid");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertNotNull(body);
        assertEquals("Lerato Dlamini", body.get("candidateName"));
        assertEquals("Project Manager", body.get("jobTitle"));
        assertEquals("Jane Referee", body.get("refereeName"));
        assertEquals(2, ((List<?>) body.get("questions")).size());

        String bodyAsString = body.toString();
        assertFalse(bodyAsString.contains("lerato@example.com"), "applicant email must never reach the referee-facing endpoint");
        assertFalse(bodyAsString.contains("+27000000000"), "applicant phone must never reach the referee-facing endpoint");
    }

    @Test
    @DisplayName("GET by an invalid, expired, or already-completed token all 404 identically")
    void getByToken_notFoundForAnyInvalidReason() {
        when(referenceCheckService.findUsableByToken("tok-invalid")).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.getByToken("tok-invalid");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNull(response.getBody(), "a 404 must carry no detail about why the token failed");
    }

    @Test
    @DisplayName("POST submit on an already-consumed token 404s rather than exposing the IllegalStateException detail")
    void submit_alreadyConsumedToken404s() {
        when(referenceCheckService.submitSelfServiceResponses(eq("tok-used"), anyList()))
                .thenThrow(new IllegalStateException("This reference check link is no longer valid."));

        ResponseEntity<?> response = controller.submit("tok-used", Map.of("answers", List.of("x")));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    @DisplayName("POST submit with a valid token completes and returns the new status")
    void submit_validToken_completes() {
        ReferenceCheck completed = referenceCheckFor("lerato@example.com", null);
        completed.setStatus(ReferenceCheckStatus.COMPLETED);
        when(referenceCheckService.submitSelfServiceResponses(eq("tok-valid"), anyList())).thenReturn(completed);

        ResponseEntity<?> response = controller.submit("tok-valid", Map.of("answers", List.of("Three years", "Yes")));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertEquals("COMPLETED", body.get("status"));
    }
}
