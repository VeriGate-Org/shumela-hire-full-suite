package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.EmailClause;
import com.arthmatic.shumelahire.entity.EmailClauseType;
import com.arthmatic.shumelahire.entity.EmailTemplate;
import com.arthmatic.shumelahire.entity.EmailTemplateKind;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.ClauseEvaluation;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.RenderedEmail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Activating a new revision must deactivate the prior one for the same kind — same "one active
 * row" discipline {@code ContractTemplateControllerTest} pins for contracts. A missed
 * deactivation here means two "active" templates exist at once and {@code findActiveByKind}
 * silently picks whichever one the GSI happens to return first.
 *
 * <p>Also pins the activate-time subject-coverage validation — a gap or ambiguity here is the one
 * shape {@code EmailTemplateRenderer}'s own "disappear quietly" fallback would otherwise mask
 * until a real send exercised it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmailTemplateControllerTest {

    @Mock
    private EmailTemplateDataRepository emailTemplateRepository;

    @Mock
    private EmailTemplateRenderer renderer;

    @InjectMocks
    private EmailTemplateController controller;

    private EmailClause defaultSubject;

    @BeforeEach
    void setUp() {
        defaultSubject = new EmailClause();
        defaultSubject.setClauseType(EmailClauseType.SUBJECT);
        defaultSubject.setBodyTemplate("Application update");
        defaultSubject.setConditional(false);

        when(emailTemplateRepository.save(any(EmailTemplate.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private EmailTemplate templateWith(String id, boolean active, EmailClause... clauses) {
        EmailTemplate t = new EmailTemplate();
        t.setId(id);
        t.setKind(EmailTemplateKind.APPLICATION_SUBMITTED);
        t.setIsActive(active);
        t.setClauses(new ArrayList<>(List.of(clauses)));
        return t;
    }

    @Test
    @DisplayName("activating deactivates the prior active revision for the same kind")
    void activatingDeactivatesThePriorRevision() {
        EmailTemplate oldActive = templateWith("old", true, defaultSubject);
        EmailTemplate target = templateWith("new", false, defaultSubject);

        when(emailTemplateRepository.findById("new")).thenReturn(java.util.Optional.of(target));
        when(emailTemplateRepository.findByKind(EmailTemplateKind.APPLICATION_SUBMITTED))
                .thenReturn(List.of(oldActive, target));

        ResponseEntity<?> response = controller.activate("new");

        ArgumentCaptor<EmailTemplate> captor = ArgumentCaptor.forClass(EmailTemplate.class);
        verify(emailTemplateRepository, org.mockito.Mockito.times(2)).save(captor.capture());

        List<EmailTemplate> saved = captor.getAllValues();
        assertFalse(saved.get(0).getIsActive(), "the prior active revision must be deactivated first");
        assertEquals("old", saved.get(0).getId());
        assertTrue(saved.get(1).getIsActive(), "the target revision must end up active");
        assertEquals("new", saved.get(1).getId());
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    @DisplayName("create assigns the next version and stays inactive")
    void createAssignsNextVersionAndStaysInactive() {
        EmailTemplate v1 = templateWith("v1", false, defaultSubject);
        v1.setVersionNumber(1);
        EmailTemplate v2 = templateWith("v2", true, defaultSubject);
        v2.setVersionNumber(2);

        when(emailTemplateRepository.findByKind(EmailTemplateKind.APPLICATION_SUBMITTED))
                .thenReturn(List.of(v1, v2));

        EmailTemplate request = new EmailTemplate();
        request.setKind(EmailTemplateKind.APPLICATION_SUBMITTED);
        request.setClauses(List.of(defaultSubject));

        ResponseEntity<EmailTemplate> response = controller.create(request);

        assertEquals(3, response.getBody().getVersionNumber());
        assertFalse(response.getBody().getIsActive());
    }

    @Test
    @DisplayName("activate rejects a template with no subject clause at all")
    void activateRejectsMissingSubject() {
        EmailTemplate target = templateWith("no-subject", false);
        when(emailTemplateRepository.findById("no-subject")).thenReturn(java.util.Optional.of(target));

        ResponseEntity<?> response = controller.activate("no-subject");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(emailTemplateRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("activate rejects a template with no default subject clause")
    void activateRejectsNoDefaultSubject() {
        EmailClause conditionalOnly = new EmailClause();
        conditionalOnly.setClauseType(EmailClauseType.SUBJECT);
        conditionalOnly.setBodyTemplate("Interview Scheduled");
        conditionalOnly.setConditional(true);
        conditionalOnly.setConditionKey("STATUS_INTERVIEW_SCHEDULED");

        EmailTemplate target = templateWith("no-default", false, conditionalOnly);
        when(emailTemplateRepository.findById("no-default")).thenReturn(java.util.Optional.of(target));

        ResponseEntity<?> response = controller.activate("no-default");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(emailTemplateRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("activate rejects two conditional subject clauses claiming the same condition key")
    void activateRejectsDuplicateConditionKey() {
        EmailClause first = new EmailClause();
        first.setClauseType(EmailClauseType.SUBJECT);
        first.setBodyTemplate("Rejected A");
        first.setConditional(true);
        first.setConditionKey("STATUS_REJECTED");

        EmailClause second = new EmailClause();
        second.setClauseType(EmailClauseType.SUBJECT);
        second.setBodyTemplate("Rejected B");
        second.setConditional(true);
        second.setConditionKey("STATUS_REJECTED");

        EmailTemplate target = templateWith("dup", false, defaultSubject, first, second);
        when(emailTemplateRepository.findById("dup")).thenReturn(java.util.Optional.of(target));

        ResponseEntity<?> response = controller.activate("dup");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(emailTemplateRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("activate accepts a template with one default and several distinct conditional subjects")
    void activateAcceptsValidCoverage() {
        EmailClause rejected = new EmailClause();
        rejected.setClauseType(EmailClauseType.SUBJECT);
        rejected.setBodyTemplate("Rejected");
        rejected.setConditional(true);
        rejected.setConditionKey("STATUS_REJECTED");

        EmailTemplate target = templateWith("valid", false, defaultSubject, rejected);
        when(emailTemplateRepository.findById("valid")).thenReturn(java.util.Optional.of(target));
        when(emailTemplateRepository.findByKind(EmailTemplateKind.APPLICATION_SUBMITTED))
                .thenReturn(List.of(target));

        ResponseEntity<?> response = controller.activate("valid");

        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    @DisplayName("preview renders the supplied draft directly, without touching the repository")
    void previewRendersUnsavedDraft() {
        EmailTemplateController.PreviewRequest request = new EmailTemplateController.PreviewRequest();
        request.setKind(EmailTemplateKind.APPLICATION_SUBMITTED);
        request.setClauses(List.of(defaultSubject));
        request.setFields(java.util.Map.of("candidateName", "Thandiwe"));
        request.setConditionContext(null);

        RenderedEmail rendered = new RenderedEmail("Application update", "<html>body</html>", "plain");
        List<ClauseEvaluation> evaluations = List.of(new ClauseEvaluation("SUBJECT", true, "default subject"));
        when(renderer.render(any(EmailTemplate.class), any(), eq(null))).thenReturn(rendered);
        when(renderer.evaluate(any(EmailTemplate.class), eq(null))).thenReturn(evaluations);

        ResponseEntity<EmailTemplateController.PreviewResponse> response = controller.preview(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Application update", response.getBody().getSubject());
        assertEquals("<html>body</html>", response.getBody().getHtml());
        assertEquals(1, response.getBody().getMatches().size());
        verify(emailTemplateRepository, org.mockito.Mockito.never()).findById(any());
    }
}
