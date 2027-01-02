package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.dto.ReportScheduleResponse;
import com.arthmatic.shumelahire.entity.ReportSchedule;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.integration.EmailService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What the sweep must get right — each of these is a way the old silence could come back.
 */
class ReportScheduleRunnerTest {

    private TenantDataRepository tenants;
    private ReportScheduleService schedules;
    private ReportTemplateService templates;
    private EmailService email;
    private EmailTemplateRenderer emailTemplateRenderer;
    private ReportScheduleRunner runner;

    /** Due schedules per tenant id, so a test can give each tenant its own work. */
    private Map<String, List<ReportScheduleResponse>> dueByTenant;

    @BeforeEach
    void setUp() {
        tenants = mock(TenantDataRepository.class);
        schedules = mock(ReportScheduleService.class);
        templates = mock(ReportTemplateService.class);
        email = mock(EmailService.class);
        dueByTenant = new java.util.HashMap<>();

        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of());
        when(tenants.findByStatus("TRIAL")).thenReturn(List.of());
        when(email.isDeliveryConfigured()).thenReturn(true);
        when(email.sendEmail(anyString(), anyString(), anyString())).thenReturn(true);
        // due() is tenant-scoped in production; here it answers from whatever context is set,
        // which is also how a test proves the context was set at all.
        when(schedules.due()).thenAnswer(i ->
                dueByTenant.getOrDefault(TenantContext.getCurrentTenant(), List.of()));

        // A real renderer over the real classpath default (register #141's PR A3) — these tests
        // assert exact rendered content (the report name, the tenant link, ASCII-only subject,
        // HTML-structure and href presence/absence), so a mocked renderer would make those checks
        // vacuous.
        EmailTemplateDataRepository emailTemplateDataRepository = mock(EmailTemplateDataRepository.class);
        when(emailTemplateDataRepository.findActiveByKind(any())).thenReturn(Optional.empty());
        emailTemplateRenderer = new EmailTemplateRenderer(emailTemplateDataRepository, "https://shumelahire.co.za");

        runner = new ReportScheduleRunner(new TenantSweep(tenants), schedules, templates, email,
                emailTemplateRenderer, "https://shumelahire.co.za");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private Tenant tenant(String id, String subdomain, String status) {
        var t = new Tenant();
        t.setId(id);
        t.setSubdomain(subdomain);
        t.setStatus(status);
        return t;
    }

    private ReportScheduleResponse due(String id, String... recipients) {
        var e = new ReportSchedule();
        e.setId(id);
        e.setReportId("report-" + id);
        e.setReportName("Time to hire");
        e.setFrequency(ReportSchedule.Frequency.WEEKLY);
        e.setRecipients(new ArrayList<>(List.of(recipients)));
        return new ReportScheduleResponse(e);
    }

    @Test
    @DisplayName("a delivered report is recorded as run, and the report's run count moves with it")
    void recordsDelivery() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        var summary = runner.sweep();

        assertThat(summary.delivered()).isEqualTo(1);
        assertThat(summary.failed()).isZero();
        verify(email).sendEmail(eq("hr@idc.co.za"), anyString(), anyString());
        verify(templates).incrementRunCount("report-s1");
        verify(schedules).recordRun("s1", true, null);
    }

    @Test
    @DisplayName("with no email channel the run is recorded as FAILED, not as a quiet success")
    void refusesToClaimDeliveryWithoutAChannel() {
        // NoOpEmailService returns true from sendEmail while sending nothing. Trusting that is how
        // a report nobody received would be recorded as delivered.
        when(email.isDeliveryConfigured()).thenReturn(false);
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        var summary = runner.sweep();

        assertThat(summary.failed()).isEqualTo(1);
        var reason = ArgumentCaptor.forClass(String.class);
        verify(schedules).recordRun(eq("s1"), eq(false), reason.capture());
        assertThat(reason.getValue()).contains("no email channel");
        verify(email, never()).sendEmail(anyString(), anyString(), anyString());
        // Nothing reached anyone, so nothing may claim the report ran.
        verify(templates, never()).incrementRunCount(anyString());
    }

    @Test
    @DisplayName("a rejected recipient is named in the stored reason")
    void namesTheRecipientThatFailed() {
        when(email.sendEmail(eq("exco@idc.co.za"), anyString(), anyString())).thenReturn(false);
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za", "exco@idc.co.za")));

        runner.sweep();

        var reason = ArgumentCaptor.forClass(String.class);
        verify(schedules).recordRun(eq("s1"), eq(false), reason.capture());
        assertThat(reason.getValue()).contains("exco@idc.co.za").doesNotContain("hr@idc.co.za");
    }

    @Test
    @DisplayName("a schedule with nobody on it fails with that reason rather than reporting success")
    void refusesAScheduleWithNoRecipients() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1")));

        runner.sweep();

        var reason = ArgumentCaptor.forClass(String.class);
        verify(schedules).recordRun(eq("s1"), eq(false), reason.capture());
        assertThat(reason.getValue()).contains("no recipients");
    }

    @Test
    @DisplayName("one tenant blowing up does not end the sweep for the others")
    void oneBadTenantDoesNotStopTheRest() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(
                tenant("broken", "broken", "ACTIVE"),
                tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));
        // The broken tenant fails inside due(), before any schedule is reached.
        when(schedules.due()).thenAnswer(i -> {
            if ("broken".equals(TenantContext.getCurrentTenant())) {
                throw new IllegalStateException("table unavailable");
            }
            return dueByTenant.getOrDefault(TenantContext.getCurrentTenant(), List.of());
        });

        var summary = runner.sweep();

        assertThat(summary.tenantErrors()).isEqualTo(1);
        assertThat(summary.delivered()).isEqualTo(1);
        verify(schedules).recordRun("s1", true, null);
    }

    @Test
    @DisplayName("only active tenants are asked for, rather than filtered afterwards")
    void sweepsActiveTenantsOnly() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of());

        var summary = runner.sweep();

        assertThat(summary.tenants()).isZero();
        // findAll() cannot answer this question: tenant rows are their own partition, so it queries
        // whichever tenant is in context and throws when none is. That is how the first live run of
        // this job failed.
        verify(tenants, never()).findAll();
        verify(schedules, never()).recordRun(anyString(), any(Boolean.class), any());
    }

    @Test
    @DisplayName("the sweep leaves the tenant context as it found it")
    void restoresTheTenantContext() {
        TenantContext.setCurrentTenant("caller");
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        runner.sweep();

        // Lambda reuses threads. Leaving "idc" behind would hand the next request another
        // tenant's data.
        assertThat(TenantContext.getCurrentTenant()).isEqualTo("caller");
    }

    @Test
    @DisplayName("the link points at the recipient's own tenant, not the bare domain")
    void linksToTheTenantsOwnHost() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        runner.sweep();

        var body = ArgumentCaptor.forClass(String.class);
        verify(email).sendEmail(anyString(), anyString(), body.capture());
        assertThat(body.getValue()).contains("https://idc.shumelahire.co.za/reports");
    }

    @Test
    @DisplayName("the report email is real branded HTML, not a hand-rolled fragment")
    void bodyIsBrandedHtml() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        runner.sweep();

        var body = ArgumentCaptor.forClass(String.class);
        verify(email).sendEmail(anyString(), anyString(), body.capture());
        assertThat(body.getValue()).contains("<!doctype html>");
        assertThat(body.getValue()).contains("Time to hire");
        assertThat(body.getValue().toLowerCase()).doesNotContain("arthmatic");
    }

    @Test
    @DisplayName("the subject is plain ASCII, because a fancy dash sent it to the spam folder")
    void keepsTheSubjectAscii() {
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        runner.sweep();

        var subject = ArgumentCaptor.forClass(String.class);
        verify(email).sendEmail(anyString(), subject.capture(), anyString());

        // An em dash forces a UTF-8 encoded Subject header, and the recipient's SpamAssassin adds
        // 2.5 points for that alone (X_UTF8_ENC_H + X_BAYES_UTF8). The message scored 6.9 against
        // a threshold of 5 with SPF, DKIM and DMARC all passing; the ASCII version reached the
        // inbox. Measured, not guessed.
        assertThat(subject.getValue()).isEqualTo("Scheduled report: Time to hire");
        assertThat(subject.getValue()).matches("\\A\\p{ASCII}*\\z");
    }

    @Test
    @DisplayName("no base URL means no link, rather than a link that goes nowhere")
    void omitsTheLinkWhenTheBaseUrlIsUnset() {
        runner = new ReportScheduleRunner(new TenantSweep(tenants), schedules, templates, email,
                emailTemplateRenderer, "");
        when(tenants.findByStatus("ACTIVE")).thenReturn(List.of(tenant("idc", "idc", "ACTIVE")));
        dueByTenant.put("idc", List.of(due("s1", "hr@idc.co.za")));

        runner.sweep();

        var body = ArgumentCaptor.forClass(String.class);
        verify(email).sendEmail(anyString(), anyString(), body.capture());
        assertThat(body.getValue()).doesNotContain("href");
        assertThat(body.getValue()).contains("Time to hire");
    }
}
