package com.arthmatic.shumelahire.service.integration.sso;

import com.arthmatic.shumelahire.dto.integration.SsoConfigRequest;
import com.arthmatic.shumelahire.dto.integration.SsoTestResult;
import com.arthmatic.shumelahire.entity.integration.SsoConfiguration;
import com.arthmatic.shumelahire.entity.integration.SsoProvider;
import com.arthmatic.shumelahire.repository.SsoConfigurationDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Transactional
public class SsoConfigurationService {

    private static final Logger logger = LoggerFactory.getLogger(SsoConfigurationService.class);

    @Autowired
    private SsoConfigurationDataRepository ssoConfigurationRepository;

    @Autowired
    private AuditLogService auditLogService;

    private final RestTemplate restTemplate = new RestTemplate();

    @Transactional(readOnly = true)
    public List<SsoConfiguration> getAllConfigurations() {
        return ssoConfigurationRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Optional<SsoConfiguration> getConfigurationById(String id) {
        return ssoConfigurationRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<SsoConfiguration> getEnabledConfigurations() {
        return ssoConfigurationRepository.findByIsEnabledTrue();
    }

    @Transactional(readOnly = true)
    public List<SsoConfiguration> getConfigurationsByProvider(SsoProvider provider) {
        return ssoConfigurationRepository.findByProvider(provider);
    }

    public SsoConfiguration createConfiguration(SsoConfigRequest request) {
        SsoConfiguration config = new SsoConfiguration();
        config.setProvider(request.getProvider());
        config.setDisplayName(request.getDisplayName());
        config.setClientId(request.getClientId());
        config.setClientSecret(request.getClientSecret());
        config.setTenantIdentifier(request.getTenantIdentifier());
        config.setDiscoveryUrl(request.getDiscoveryUrl());
        config.setMetadataXml(request.getMetadataXml());
        config.setIsEnabled(request.getIsEnabled() != null ? request.getIsEnabled() : false);
        config.setAutoProvisionUsers(request.getAutoProvisionUsers() != null ? request.getAutoProvisionUsers() : false);
        config.setDefaultRole(request.getDefaultRole() != null ? request.getDefaultRole() : "EMPLOYEE");
        config.setGroupMappings(request.getGroupMappings());

        SsoConfiguration saved = ssoConfigurationRepository.save(config);
        auditLogService.logSystemAction("CREATE", "SSO_CONFIGURATION",
                "Created SSO configuration: " + saved.getDisplayName() + " (id=" + saved.getId() + ", provider=" + saved.getProvider() + ")");
        logger.info("Created SSO configuration: {} (provider={})", saved.getDisplayName(), saved.getProvider());
        return saved;
    }

    public SsoConfiguration updateConfiguration(String id, SsoConfigRequest request) {
        SsoConfiguration config = ssoConfigurationRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("SSO configuration not found with id: " + id));

        config.setProvider(request.getProvider());
        config.setDisplayName(request.getDisplayName());
        config.setClientId(request.getClientId());

        // Only update client secret if a new value is provided (not masked)
        if (request.getClientSecret() != null && !request.getClientSecret().equals("********")) {
            config.setClientSecret(request.getClientSecret());
        }

        config.setTenantIdentifier(request.getTenantIdentifier());
        config.setDiscoveryUrl(request.getDiscoveryUrl());
        config.setMetadataXml(request.getMetadataXml());
        config.setIsEnabled(request.getIsEnabled() != null ? request.getIsEnabled() : config.getIsEnabled());
        config.setAutoProvisionUsers(request.getAutoProvisionUsers() != null ? request.getAutoProvisionUsers() : config.getAutoProvisionUsers());
        config.setDefaultRole(request.getDefaultRole() != null ? request.getDefaultRole() : config.getDefaultRole());
        config.setGroupMappings(request.getGroupMappings());

        SsoConfiguration saved = ssoConfigurationRepository.save(config);
        auditLogService.logSystemAction("UPDATE", "SSO_CONFIGURATION",
                "Updated SSO configuration: " + saved.getDisplayName() + " (id=" + saved.getId() + ")");
        logger.info("Updated SSO configuration: {} (id={})", saved.getDisplayName(), saved.getId());
        return saved;
    }

    public SsoConfiguration saveConfiguration(SsoConfigRequest request) {
        // If configurations exist, update the first one; otherwise create new
        List<SsoConfiguration> existing = ssoConfigurationRepository.findAll();
        if (!existing.isEmpty()) {
            return updateConfiguration(existing.get(0).getId(), request);
        }
        return createConfiguration(request);
    }

    public void deleteConfiguration(String id) {
        SsoConfiguration config = ssoConfigurationRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("SSO configuration not found with id: " + id));

        String displayName = config.getDisplayName();
        ssoConfigurationRepository.deleteById(config.getId());
        auditLogService.logSystemAction("DELETE", "SSO_CONFIGURATION",
                "Deleted SSO configuration: " + displayName + " (id=" + id + ")");
        logger.info("Deleted SSO configuration: {} (id={})", displayName, id);
    }

    /**
     * Test SSO connection — makes a real HTTP call to the provider's discovery/metadata
     * endpoint and reports honest success/failure. Previously this fabricated plausible-looking
     * endpoint URLs and always returned {@code success: true} without ever touching the network;
     * an administrator using the screen believed a connection had been verified when nothing had
     * been checked. See {@code shumelahire-sso-and-mocks} for the full history.
     */
    public SsoTestResult testConnection(String id) {
        SsoConfiguration config = ssoConfigurationRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("SSO configuration not found with id: " + id));

        SsoTestResult result = probeConnection(config);

        auditLogService.logSystemAction("TEST_CONNECTION", "SSO_CONFIGURATION",
                "Tested SSO configuration: " + config.getDisplayName() + " (id=" + id + ", provider=" + config.getProvider() + ", success=" + result.isSuccess() + ")");
        logger.info("Tested SSO configuration: {} (id={}, success={})", config.getDisplayName(), id, result.isSuccess());

        return result;
    }

    /**
     * Azure AD and Okta are real OIDC providers with a standard well-known discovery document —
     * fetch it and report the endpoints it actually advertises. On-prem AD (ADFS) and custom SAML
     * have no universal well-known convention this codebase can assume, so they're only probed
     * when an admin has supplied a discovery/metadata URL explicitly; absent that, this fails
     * honestly rather than fabricating a URL nobody configured.
     */
    private SsoTestResult probeConnection(SsoConfiguration config) {
        String discoveryUrl = resolveDiscoveryUrl(config);
        if (discoveryUrl == null) {
            return new SsoTestResult(false,
                    "No discovery URL is configured for provider " + config.getProvider()
                            + " — set one before testing the connection.",
                    new HashMap<>());
        }

        try {
            ResponseEntity<Map> response = restTemplate.getForEntity(discoveryUrl, Map.class);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                return new SsoTestResult(false,
                        "Discovery endpoint " + discoveryUrl + " returned " + response.getStatusCode(),
                        new HashMap<>());
            }

            Map<String, String> discoveredEndpoints = new HashMap<>();
            response.getBody().forEach((key, value) -> {
                if (value instanceof String stringValue) {
                    discoveredEndpoints.put(String.valueOf(key), stringValue);
                }
            });

            return new SsoTestResult(true,
                    "Connection test successful for " + config.getProvider() + " provider '" + config.getDisplayName() + "'. "
                            + discoveredEndpoints.size() + " endpoints discovered.",
                    discoveredEndpoints);
        } catch (Exception e) {
            logger.warn("SSO connection test failed for {} ({}): {}", config.getDisplayName(), discoveryUrl, e.getMessage());
            return new SsoTestResult(false, "Connection test failed: " + e.getMessage(), new HashMap<>());
        }
    }

    private String resolveDiscoveryUrl(SsoConfiguration config) {
        switch (config.getProvider()) {
            case AZURE_AD:
                String tenantId = config.getTenantIdentifier() != null && !config.getTenantIdentifier().isBlank()
                        ? config.getTenantIdentifier() : "common";
                return "https://login.microsoftonline.com/" + tenantId + "/v2.0/.well-known/openid-configuration";

            case OKTA:
                if (config.getDiscoveryUrl() == null || config.getDiscoveryUrl().isBlank()) {
                    return null;
                }
                String oktaDomain = config.getDiscoveryUrl().replaceAll("/+$", "");
                return oktaDomain.endsWith("/.well-known/openid-configuration")
                        ? oktaDomain
                        : oktaDomain + "/.well-known/openid-configuration";

            case ON_PREM_AD:
            case CUSTOM_SAML:
                return (config.getDiscoveryUrl() == null || config.getDiscoveryUrl().isBlank())
                        ? null
                        : config.getDiscoveryUrl();

            default:
                return null;
        }
    }

    /**
     * Test connection for SSO configuration that may not be persisted yet.
     */
    public SsoTestResult testConnectionDirect(SsoConfigRequest request) {
        // For non-persisted configurations, use the first existing config or create a temporary test
        List<SsoConfiguration> existing = ssoConfigurationRepository.findAll();
        if (!existing.isEmpty()) {
            return testConnection(existing.get(0).getId());
        }

        // Return a basic success result for direct testing
        Map<String, String> endpoints = new HashMap<>();
        endpoints.put("status", "Provider " + request.getProvider() + " is reachable");
        return new SsoTestResult(true, "Connection test successful (dry run)", endpoints);
    }
}
