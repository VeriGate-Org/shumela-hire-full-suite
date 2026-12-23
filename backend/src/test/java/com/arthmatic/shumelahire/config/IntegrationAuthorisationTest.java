package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The "Integrations" settings area (status, Sage, SSO) is meant for ADMIN only — HR_MANAGER
 * previously admitted at the method level, matching a frontend permission that showed the same
 * three screens to HR_MANAGER too.
 * <p>
 * {@code /api/integrations/**}'s own URL-matcher rule in both security configs stays
 * {@code hasAnyRole("ADMIN", "HR_MANAGER")} deliberately — it is a shared floor with
 * OutlookController (ADMIN, HR_MANAGER, RECRUITER) and MsTeamsController (ADMIN, HR_MANAGER) under
 * the same path prefix, which are calendar-sync endpoints RECRUITER and HR_MANAGER genuinely use
 * day to day and have nothing to do with this settings area. Each controller's own
 * {@code @PreAuthorize} is the actual boundary; this test pins that layer only.
 */
class IntegrationAuthorisationTest {

    private static final Path INTEGRATION_STATUS =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/IntegrationStatusController.java");
    private static final Path SAGE =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/integration/SageIntegrationController.java");
    private static final Path SSO =
            Path.of("src/main/java/com/arthmatic/shumelahire/controller/integration/SsoController.java");

    private String read(Path p) throws IOException {
        return Files.readString(p);
    }

    @Test
    @DisplayName("IntegrationStatusController is ADMIN-only at class level")
    void integrationStatusIsAdminOnly() throws IOException {
        assertTrue(read(INTEGRATION_STATUS).contains("@PreAuthorize(\"hasRole('ADMIN')\")"),
                "expected a class-level @PreAuthorize(\"hasRole('ADMIN')\") on IntegrationStatusController");
    }

    @Test
    @DisplayName("SageIntegrationController is ADMIN-only at class level")
    void sageIsAdminOnly() throws IOException {
        assertTrue(read(SAGE).contains("@PreAuthorize(\"hasRole('ADMIN')\")"),
                "expected a class-level @PreAuthorize(\"hasRole('ADMIN')\") on SageIntegrationController");
    }

    @Test
    @DisplayName("SsoController is ADMIN-only at class level")
    void ssoIsAdminOnly() throws IOException {
        // Already true before this change — the frontend's authorisationAlignment test had
        // 'sso-configuration' pinned to ['ADMIN', 'HR_MANAGER'], which never matched this
        // controller. Pinned here so the backend side of that drift cannot recur unnoticed.
        assertTrue(read(SSO).contains("@PreAuthorize(\"hasRole('ADMIN')\")"),
                "expected a class-level @PreAuthorize(\"hasRole('ADMIN')\") on SsoController");
    }
}
