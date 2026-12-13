package com.arthmatic.shumelahire.service.integration.sso;

import com.arthmatic.shumelahire.dto.integration.SsoTestResult;
import com.arthmatic.shumelahire.entity.integration.SsoConfiguration;
import com.arthmatic.shumelahire.entity.integration.SsoProvider;
import com.arthmatic.shumelahire.repository.SsoConfigurationDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@code testConnection} used to fabricate plausible endpoint URLs and always return
 * {@code success: true} without ever making a network call — an administrator believed a
 * connection had been verified when nothing had been checked. These tests cover the real
 * behaviour: a genuine HTTP call, honest failure on a bad response or no configured endpoint.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SsoConfigurationServiceTest {

    @Mock
    private SsoConfigurationDataRepository ssoConfigurationRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private RestTemplate restTemplate;

    private SsoConfigurationService service;

    @BeforeEach
    void setUp() {
        service = new SsoConfigurationService();
        ReflectionTestUtils.setField(service, "ssoConfigurationRepository", ssoConfigurationRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "restTemplate", restTemplate);
    }

    private SsoConfiguration config(SsoProvider provider, String tenantIdentifier, String discoveryUrl) {
        SsoConfiguration config = new SsoConfiguration();
        config.setId("cfg-1");
        config.setProvider(provider);
        config.setDisplayName("IDC " + provider);
        config.setTenantIdentifier(tenantIdentifier);
        config.setDiscoveryUrl(discoveryUrl);
        return config;
    }

    @Test
    @DisplayName("Azure AD: a successful discovery call reports success and the real discovered endpoints")
    void azureAdSuccessfulProbe() {
        SsoConfiguration cfg = config(SsoProvider.AZURE_AD, "idc-tenant-id", null);
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));

        Map<String, Object> body = Map.of(
            "authorization_endpoint", "https://login.microsoftonline.com/idc-tenant-id/oauth2/v2.0/authorize",
            "token_endpoint", "https://login.microsoftonline.com/idc-tenant-id/oauth2/v2.0/token"
        );
        when(restTemplate.getForEntity(
                eq("https://login.microsoftonline.com/idc-tenant-id/v2.0/.well-known/openid-configuration"),
                eq(Map.class)))
            .thenReturn(new ResponseEntity<>(body, HttpStatus.OK));

        SsoTestResult result = service.testConnection("cfg-1");

        assertTrue(result.isSuccess());
        assertEquals(2, result.getDiscoveredEndpoints().size());
        assertEquals("https://login.microsoftonline.com/idc-tenant-id/oauth2/v2.0/token",
                result.getDiscoveredEndpoints().get("token_endpoint"));
    }

    @Test
    @DisplayName("Azure AD: a non-2xx response is an honest failure, not a fabricated success")
    void azureAdNonSuccessStatusIsAFailure() {
        SsoConfiguration cfg = config(SsoProvider.AZURE_AD, "idc-tenant-id", null);
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));
        when(restTemplate.getForEntity(anyString(), eq(Map.class)))
            .thenReturn(new ResponseEntity<>(HttpStatus.NOT_FOUND));

        SsoTestResult result = service.testConnection("cfg-1");

        assertFalse(result.isSuccess());
    }

    @Test
    @DisplayName("Azure AD: a network exception is an honest failure")
    void azureAdNetworkFailureIsAFailure() {
        SsoConfiguration cfg = config(SsoProvider.AZURE_AD, "idc-tenant-id", null);
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));
        when(restTemplate.getForEntity(anyString(), eq(Map.class)))
            .thenThrow(new RuntimeException("connection timed out"));

        SsoTestResult result = service.testConnection("cfg-1");

        assertFalse(result.isSuccess());
        assertTrue(result.getMessage().contains("connection timed out"));
    }

    @Test
    @DisplayName("Okta: no discovery URL configured fails honestly without ever calling the network")
    void oktaWithNoDiscoveryUrlFailsWithoutNetworkCall() {
        SsoConfiguration cfg = config(SsoProvider.OKTA, null, null);
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));

        SsoTestResult result = service.testConnection("cfg-1");

        assertFalse(result.isSuccess());
        verifyNoInteractions(restTemplate);
    }

    @Test
    @DisplayName("On-prem AD: no discovery URL configured fails honestly, not with a fabricated adfs.example.com URL")
    void onPremAdWithNoDiscoveryUrlFails() {
        SsoConfiguration cfg = config(SsoProvider.ON_PREM_AD, null, null);
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));

        SsoTestResult result = service.testConnection("cfg-1");

        assertFalse(result.isSuccess());
        verifyNoInteractions(restTemplate);
    }

    @Test
    @DisplayName("On-prem AD: a configured discovery URL is actually probed")
    void onPremAdWithDiscoveryUrlIsProbed() {
        SsoConfiguration cfg = config(SsoProvider.ON_PREM_AD, null, "https://adfs.idc.co.za/metadata");
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));
        when(restTemplate.getForEntity(eq("https://adfs.idc.co.za/metadata"), eq(Map.class)))
            .thenReturn(new ResponseEntity<>(Map.of("issuer", "https://adfs.idc.co.za"), HttpStatus.OK));

        SsoTestResult result = service.testConnection("cfg-1");

        assertTrue(result.isSuccess());
        verify(restTemplate).getForEntity(eq("https://adfs.idc.co.za/metadata"), eq(Map.class));
    }

    @Test
    @DisplayName("every test writes an audit log entry reflecting the real outcome")
    void auditLogReflectsRealOutcome() {
        SsoConfiguration cfg = config(SsoProvider.OKTA, null, null);
        when(ssoConfigurationRepository.findById("cfg-1")).thenReturn(Optional.of(cfg));

        service.testConnection("cfg-1");

        verify(auditLogService).logSystemAction(eq("TEST_CONNECTION"), eq("SSO_CONFIGURATION"),
                contains("success=false"));
    }
}
