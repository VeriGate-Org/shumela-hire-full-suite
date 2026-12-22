package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.dto.integration.SsoGroupMapping;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.integration.sso.SsoGroupMappingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Converts a Cognito JWT into a Spring Security authentication token,
 * mapping cognito:groups claim values to ROLE_* authorities.
 */
@Component
public class CognitoJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final Logger logger = LoggerFactory.getLogger(CognitoJwtConverter.class);

    private static final Set<String> KNOWN_ROLES = Set.of(
            "PLATFORM_OWNER",
            "ADMIN",
            "EXECUTIVE",
            "HR_MANAGER",
            "LINE_MANAGER",
            "HIRING_MANAGER",
            "RECRUITER",
            "HR_ADMINISTRATOR",
            "INTERVIEWER",
            "EMPLOYEE",
            "APPLICANT",
            "TA_MANAGER"
    );

    private final UserDataRepository userRepository;
    private final SignInAuditRecorder signInAuditRecorder;
    private final SsoGroupMappingService ssoGroupMappingService;

    public CognitoJwtConverter(UserDataRepository userRepository, SignInAuditRecorder signInAuditRecorder,
                                SsoGroupMappingService ssoGroupMappingService) {
        this.userRepository = userRepository;
        this.signInAuditRecorder = signInAuditRecorder;
        this.ssoGroupMappingService = ssoGroupMappingService;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Collection<GrantedAuthority> authorities = extractAuthorities(jwt);
        String principal = extractPrincipal(jwt);

        // Extract tenant_id from JWT custom attribute and set in TenantContext.
        // The JWT may store the subdomain (e.g. "uthukela") while TenantResolutionFilter
        // resolves it to the full DynamoDB ID (e.g. "97282820-uthukela"). Accept either form.
        String tenantId = jwt.getClaimAsString("custom:tenant_id");
        if (tenantId != null && !tenantId.isBlank()) {
            String currentTenant = TenantContext.getCurrentTenant();
            if (currentTenant != null && !"default".equals(currentTenant)
                    && !"platform".equals(currentTenant)
                    && !currentTenant.equals(tenantId)
                    && !currentTenant.endsWith("-" + tenantId)) {
                throw new SecurityException("JWT tenant_id does not match resolved tenant");
            }
            // Keep the full resolved tenant ID (not the JWT subdomain) so DynamoDB queries work
            if (currentTenant == null || "default".equals(currentTenant)) {
                TenantContext.setCurrentTenant(tenantId);
            }
        }

        // Tenant is resolved by this point, so the row is filed against the right tenant. This is
        // deduplicated per sign-in and never throws — see SignInAuditRecorder.
        signInAuditRecorder.recordSignIn(
                jwt,
                principal,
                authorities.stream().map(GrantedAuthority::getAuthority).toList());

        return new JwtAuthenticationToken(jwt, authorities, principal);
    }

    private String extractPrincipal(Jwt jwt) {
        // Cognito puts the username in the "cognito:username" claim or "sub"
        String username = jwt.getClaimAsString("cognito:username");
        if (username != null) {
            return username;
        }
        username = jwt.getClaimAsString("username");
        if (username != null) {
            return username;
        }
        return jwt.getSubject();
    }

    private Collection<GrantedAuthority> extractAuthorities(Jwt jwt) {
        String principal = extractPrincipal(jwt);
        LinkedHashSet<String> roleAuthorities = new LinkedHashSet<>();
        String resolvedVia = "DEFAULT";

        // Map cognito:groups to ROLE_* authorities. A tenant admin may have configured an explicit
        // AD-group -> role mapping (SsoConfiguration.groupMappings); try that first, falling back
        // to the direct KNOWN_ROLES match so tenants with no mappings configured see unchanged
        // behaviour.
        List<String> groups = extractGroups(jwt);
        for (String group : groups) {
            resolveViaConfiguredMapping(group)
                    .or(() -> normalizeRole(group))
                    .ifPresent(role -> roleAuthorities.add("ROLE_" + role));
        }
        if (!roleAuthorities.isEmpty()) {
            resolvedVia = "cognito:groups=" + groups;
        }

        // Fallback to explicit role claims when groups are absent.
        if (roleAuthorities.isEmpty()) {
            extractExplicitRole(jwt).ifPresent(role -> {
                roleAuthorities.add("ROLE_" + role);
            });
            if (!roleAuthorities.isEmpty()) {
                resolvedVia = "explicit-claim";
            }
        }

        // Final fallback to role persisted in our tenant user record.
        if (roleAuthorities.isEmpty()) {
            resolveRoleFromDatabase(jwt).ifPresent(role -> {
                roleAuthorities.add("ROLE_" + role);
            });
            if (!roleAuthorities.isEmpty()) {
                resolvedVia = "database";
            }
        }

        if (roleAuthorities.isEmpty()) {
            // Federated users without resolved role default to APPLICANT.
            roleAuthorities.add("ROLE_APPLICANT");
        }

        logger.info("Role resolution for [{}]: via={}, authorities={}", principal, resolvedVia, roleAuthorities);

        List<GrantedAuthority> authorities = new ArrayList<>();
        roleAuthorities.forEach(role -> authorities.add(new SimpleGrantedAuthority(role)));

        // Add default authenticated authority
        authorities.add(new SimpleGrantedAuthority("ROLE_USER"));

        return Collections.unmodifiableList(authorities);
    }

    @SuppressWarnings("unchecked")
    private List<String> extractGroups(Jwt jwt) {
        Object rawGroups = jwt.getClaims().get("cognito:groups");
        if (rawGroups instanceof List<?> groups) {
            List<String> values = new ArrayList<>();
            for (Object group : groups) {
                if (group != null) {
                    values.add(String.valueOf(group));
                }
            }
            return values;
        }
        if (rawGroups instanceof String groupString && !groupString.isBlank()) {
            return List.of(groupString.split(","));
        }
        List<String> groups = jwt.getClaimAsStringList("cognito:groups");
        return groups != null ? groups : List.of();
    }

    private Optional<String> extractExplicitRole(Jwt jwt) {
        String customRole = jwt.getClaimAsString("custom:role");
        if (customRole != null && !customRole.isBlank()) {
            return normalizeRole(customRole);
        }
        String role = jwt.getClaimAsString("role");
        if (role != null && !role.isBlank()) {
            return normalizeRole(role);
        }
        return Optional.empty();
    }

    private Optional<String> resolveRoleFromDatabase(Jwt jwt) {
        String tenantId = resolveTenantId(jwt);
        if (tenantId == null || tenantId.isBlank()) {
            return Optional.empty();
        }

        String email = jwt.getClaimAsString("email");
        if (email != null && !email.isBlank()) {
            Optional<String> role = userRepository.findByEmail(email)
                    .map(User::getRole)
                    .map(Enum::name);
            if (role.isPresent()) {
                return role;
            }
        }

        for (String username : extractUsernames(jwt)) {
            if (username == null || username.isBlank()) {
                continue;
            }
            Optional<String> role = userRepository.findByUsername(username)
                    .map(User::getRole)
                    .map(Enum::name);
            if (role.isPresent()) {
                return role;
            }
        }

        return Optional.empty();
    }

    private String resolveTenantId(Jwt jwt) {
        // Prefer the fully resolved tenant ID from TenantResolutionFilter (e.g. "97282820-uthukela")
        // over the JWT claim which may hold only the subdomain (e.g. "uthukela").
        String currentTenant = TenantContext.getCurrentTenant();
        if (currentTenant != null && !currentTenant.isBlank()
                && !"default".equals(currentTenant) && !"platform".equals(currentTenant)) {
            return currentTenant;
        }
        String tenantId = jwt.getClaimAsString("custom:tenant_id");
        if (tenantId != null && !tenantId.isBlank()) {
            return tenantId;
        }
        return null;
    }

    private List<String> extractUsernames(Jwt jwt) {
        List<String> usernames = new ArrayList<>();

        String cognitoUsername = jwt.getClaimAsString("cognito:username");
        if (cognitoUsername != null && !cognitoUsername.isBlank()) {
            usernames.add(cognitoUsername);
        }

        String username = jwt.getClaimAsString("username");
        if (username != null && !username.isBlank()) {
            usernames.add(username);
        }

        String preferredUsername = jwt.getClaimAsString("preferred_username");
        if (preferredUsername != null && !preferredUsername.isBlank()) {
            usernames.add(preferredUsername);
        }

        if (usernames.isEmpty()) {
            String subject = jwt.getSubject();
            if (subject != null && !subject.isBlank()) {
                usernames.add(subject);
            }
        }

        return usernames;
    }

    /**
     * Resolve a raw Cognito group name against the tenant's configured SSO group mappings
     * (set via the SSO configuration screens), if any.
     *
     * <p>The mapped role still has to pass {@link #normalizeRole(String)}'s {@link #KNOWN_ROLES}
     * gate below — a configured mapping can only select among the roles that already exist, it
     * can never mint a new authority string from admin-entered config. This is the one
     * load-bearing safety property: without it, a typo or a compromised SSO config could grant
     * an arbitrary authority.
     *
     * <p>Never throws — a lookup failure here must not break authentication for every signed-in
     * user, it should simply fall back to the direct {@code KNOWN_ROLES} match the caller already
     * performs next.
     */
    private Optional<String> resolveViaConfiguredMapping(String group) {
        if (group == null || group.isBlank()) {
            return Optional.empty();
        }
        List<SsoGroupMapping> mappings;
        try {
            mappings = ssoGroupMappingService.getGroupMappingsForTenant();
        } catch (Exception e) {
            logger.warn("Failed to load SSO group mappings, falling back to direct role matching: {}", e.getMessage());
            return Optional.empty();
        }
        return mappings.stream()
                .filter(mapping -> group.equalsIgnoreCase(mapping.getAdGroupName()))
                .findFirst()
                .map(SsoGroupMapping::getMappedRole)
                .flatMap(this::normalizeRole);
    }

    private Optional<String> normalizeRole(String rawRole) {
        if (rawRole == null || rawRole.isBlank()) {
            return Optional.empty();
        }

        String normalized = rawRole.trim()
                .toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');

        if (normalized.startsWith("ROLE_")) {
            normalized = normalized.substring(5);
        }

        if (!KNOWN_ROLES.contains(normalized)) {
            logger.debug("Ignoring unknown role claim value: {}", rawRole);
            return Optional.empty();
        }

        return Optional.of(normalized);
    }
}
