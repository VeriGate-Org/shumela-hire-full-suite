package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * description/justification are rich-text HTML now, and RequisitionController binds
 * {@code Requisition} directly from the request body with no DTO/@Valid in between — so the
 * service layer is the only place a stored-XSS payload sent via a direct API call gets caught.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionSanitizationTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private AuditLogService auditLogService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createStripsScriptTagsFromDescriptionAndJustification() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Risk Manager");
        requisition.setDescription("<p>Role</p><script>alert(1)</script>");
        requisition.setJustification("<p>Budget approved</p><img src=x onerror=alert(1)>");

        Requisition saved = service.create(requisition);

        assertEquals("<p>Role</p>", saved.getDescription());
        assertEquals("<p>Budget approved</p>", saved.getJustification());
    }

    @Test
    void updateStripsScriptTagsFromDescriptionAndJustification() {
        Requisition existing = new Requisition();
        existing.setId("req-1");
        existing.setDescription("<p>Old</p>");
        existing.setJustification("<p>Old reason</p>");
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(existing));

        Requisition updated = new Requisition();
        updated.setDescription("<p>New</p><script>alert(1)</script>");
        updated.setJustification("<p>New reason</p><script>alert(2)</script>");

        Requisition saved = service.update("req-1", updated, "actor-1");

        assertEquals("<p>New</p>", saved.getDescription());
        assertEquals("<p>New reason</p>", saved.getJustification());
    }
}
