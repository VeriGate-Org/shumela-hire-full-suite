package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.AuditLog;
import com.arthmatic.shumelahire.repository.AuditLogDataRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The role of whoever acted, recorded on every entry.
 *
 * <p>Register #135. {@code userRole} has been on {@link AuditLog} since it was written and was
 * populated by exactly one path — the admin {@code POST /api/audit} — so all ~300 genuine call
 * sites left it null and the console's CSV export carried a <b>"User Role" column that was
 * structurally always blank</b>. A reviewer could not tell whether an action was taken by a
 * recruiter or an administrator, which is usually the first thing they want to know.
 *
 * <p>Read from the granted authorities rather than the {@code cognito:groups} claim, so it works
 * under {@code SecurityConfig} (dev/test) as well as {@code CognitoSecurityConfig} — both populate
 * authorities, only one has the claim.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuditLogRoleAndExportTest {

    @Mock private AuditLogDataRepository auditLogRepository;

    private AuditLogService service;

    @BeforeEach
    void setUp() {
        service = new AuditLogService(auditLogRepository);
        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void signedInAs(String principal, String... roles) {
        var authorities = java.util.Arrays.stream(roles)
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "n/a", authorities));
    }

    private AuditLog saved() {
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("The actor's role is recorded on an ordinary entry")
    void roleIsRecorded() {
        signedInAs("recruiter@idc.co.za", "RECRUITER");

        service.logUserAction("user-1", "STATUS_UPDATED", "APPLICATION", "app-1", "Rejected");

        assertEquals("RECRUITER", saved().getUserRole());
    }

    @Test
    @DisplayName("Two roles are both recorded, rather than one being silently dropped")
    void bothRolesAreRecorded() {
        signedInAs("hybrid@idc.co.za", "RECRUITER", "HIRING_MANAGER");

        service.logUserAction("user-1", "STATUS_UPDATED", "APPLICATION", "app-1", "Rejected");

        // Sorted and joined: a user with two roles acted as both, and dropping one would make the
        // trail quietly wrong rather than visibly unusual.
        assertEquals("HIRING_MANAGER,RECRUITER", saved().getUserRole());
    }

    @Test
    @DisplayName("No authentication means no role, not a crash and not a guess")
    void noAuthenticationIsRecordedAsAbsent() {
        SecurityContextHolder.clearContext();

        service.logUserAction("system", "RETENTION_SWEEP", "APPLICATION", "app-1", "Automated");

        assertNull(saved().getUserRole());
    }

    @Test
    @DisplayName("Non-role authorities are ignored — a scope is not a role")
    void onlyRoleAuthoritiesCount() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("svc", "n/a",
                        List.of(new SimpleGrantedAuthority("SCOPE_audit.read"))));

        service.logUserAction("svc", "EXPORTED", "AUDIT", "all", "Export");

        assertNull(saved().getUserRole());
    }

    @Test
    @DisplayName("An explicitly supplied role still wins, and that path now normalises its entity type")
    void explicitRoleWinsAndEntityTypeIsNormalised() {
        signedInAs("admin@idc.co.za", "ADMIN");

        service.saveLog("user-9", "MANUAL_NOTE", "offer", "offer-1", "Recorded by hand", "HR_MANAGER");

        AuditLog log = saved();
        assertEquals("HR_MANAGER", log.getUserRole());
        // This path used to skip normaliseEntityType, so a manual entry could reintroduce the
        // "Offer" vs "OFFER" split that was centrally fixed — and then be invisible to a lookup
        // for the other spelling.
        assertEquals("OFFER", log.getEntityType());
    }

    @Test
    @DisplayName("A blank supplied role falls back to the token rather than storing an empty string")
    void blankSuppliedRoleFallsBack() {
        signedInAs("admin@idc.co.za", "ADMIN");

        service.saveLog("user-9", "MANUAL_NOTE", "OFFER", "offer-1", "Recorded by hand", "   ");

        assertEquals("ADMIN", saved().getUserRole());
    }

    @Test
    @DisplayName("The caller's address is recorded on the entry")
    void ipIsRecorded() {
        signedInAs("recruiter@idc.co.za", "RECRUITER");
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "41.13.8.2, 130.176.1.5");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            service.logUserAction("user-1", "STATUS_UPDATED", "APPLICATION", "app-1", "Rejected");

            // Register #136, on IDC's decision. The edge address would collapse every caller into
            // one, so it is the first X-Forwarded-For entry — see ClientIp for what that is worth.
            assertEquals("41.13.8.2", saved().getIpAddress());
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("A background job has no address, and records none rather than a placeholder")
    void noRequestMeansNoAddress() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();

        service.logUserAction("system", "RETENTION_SWEEP", "APPLICATION", "app-1", "Automated");

        // Null rather than "unknown": a scheduled sweep genuinely has no address, and a placeholder
        // would make the column lie instead of be empty.
        assertNull(saved().getIpAddress());
    }
}
