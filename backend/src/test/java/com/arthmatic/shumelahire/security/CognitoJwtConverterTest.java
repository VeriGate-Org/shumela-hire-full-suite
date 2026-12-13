package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.dto.integration.SsoGroupMapping;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.integration.sso.SsoGroupMappingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Until this converter was wired up, an admin could configure an SSO group mapping on the
 * {@code SsoConfiguration} screens and it would never be consulted — see
 * {@code shumelahire-sso-and-mocks}. These tests cover the three states that matter: a
 * configured mapping that resolves to a real role, a configured mapping to a role that does not
 * exist (must not grant it), and no mapping configured at all (must behave exactly as before).
 */
class CognitoJwtConverterTest {

    private UserDataRepository userRepository;
    private SignInAuditRecorder signInAuditRecorder;
    private SsoGroupMappingService ssoGroupMappingService;
    private CognitoJwtConverter converter;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserDataRepository.class);
        signInAuditRecorder = mock(SignInAuditRecorder.class);
        ssoGroupMappingService = mock(SsoGroupMappingService.class);
        converter = new CognitoJwtConverter(userRepository, signInAuditRecorder, ssoGroupMappingService);
    }

    private Jwt tokenWithGroups(String... groups) {
        return Jwt.withTokenValue("token-" + String.join("-", groups))
                .header("alg", "RS256")
                .claim("sub", "test-subject")
                .claim("cognito:username", "test-subject")
                .claim("cognito:groups", List.of(groups))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
    }

    private List<String> authorityStrings(AbstractAuthenticationToken token) {
        return token.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    @DisplayName("a configured group mapping to a known role grants that role")
    void configuredMappingResolvesToMappedRole() {
        when(ssoGroupMappingService.getGroupMappingsForTenant())
                .thenReturn(List.of(new SsoGroupMapping("IDC-HR-Managers", "HR_MANAGER")));

        AbstractAuthenticationToken token = converter.convert(tokenWithGroups("IDC-HR-Managers"));

        assertThat(authorityStrings(token)).contains("ROLE_HR_MANAGER");
    }

    @Test
    @DisplayName("a configured mapping to an unknown role is rejected, not granted")
    void configuredMappingToUnknownRoleIsRejected() {
        when(ssoGroupMappingService.getGroupMappingsForTenant())
                .thenReturn(List.of(new SsoGroupMapping("IDC-Super-Admins", "SUPERADMIN")));

        AbstractAuthenticationToken token = converter.convert(tokenWithGroups("IDC-Super-Admins"));

        List<String> authorities = authorityStrings(token);
        assertThat(authorities).doesNotContain("ROLE_SUPERADMIN");
        // Falls through to the direct KNOWN_ROLES match (which also fails for this group name),
        // then to the final default.
        assertThat(authorities).contains("ROLE_APPLICANT");
    }

    @Test
    @DisplayName("no mapping configured behaves exactly as before — direct KNOWN_ROLES match")
    void noMappingConfiguredFallsBackToDirectMatch() {
        when(ssoGroupMappingService.getGroupMappingsForTenant()).thenReturn(List.of());

        AbstractAuthenticationToken token = converter.convert(tokenWithGroups("HR_MANAGER"));

        assertThat(authorityStrings(token)).contains("ROLE_HR_MANAGER");
    }

    @Test
    @DisplayName("a failure loading group mappings falls back to direct matching rather than breaking sign-in")
    void mappingLookupFailureFallsBackGracefully() {
        when(ssoGroupMappingService.getGroupMappingsForTenant()).thenThrow(new RuntimeException("DynamoDB unavailable"));

        AbstractAuthenticationToken token = converter.convert(tokenWithGroups("HR_MANAGER"));

        assertThat(authorityStrings(token)).contains("ROLE_HR_MANAGER");
    }

    @Test
    @DisplayName("every converted token carries ROLE_USER")
    void alwaysGrantsRoleUser() {
        when(ssoGroupMappingService.getGroupMappingsForTenant()).thenReturn(List.of());

        AbstractAuthenticationToken token = converter.convert(tokenWithGroups("HR_MANAGER"));

        assertThat(authorityStrings(token)).contains("ROLE_USER");
    }
}
