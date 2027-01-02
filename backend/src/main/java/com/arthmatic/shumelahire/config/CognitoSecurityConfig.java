package com.arthmatic.shumelahire.config;

import com.arthmatic.shumelahire.config.tenant.TenantResolutionFilter;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.security.CognitoJwtConverter;
import com.arthmatic.shumelahire.security.CognitoUserProvisioningFilter;
import com.arthmatic.shumelahire.security.RateLimitFilter;
import com.arthmatic.shumelahire.security.ViewOnlyRoleMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Security configuration for deployed environments (cloud, ppe, prod).
 * Uses Spring Security OAuth2 Resource Server with Cognito JWT validation.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@Profile({"cloud", "prod"})
public class CognitoSecurityConfig {

    @Autowired
    private RateLimitFilter rateLimitFilter;

    @Autowired
    private CognitoUserProvisioningFilter cognitoUserProvisioningFilter;

    @Autowired
    private TenantDataRepository tenantRepository;

    @Autowired
    private Environment environment;

    @Autowired
    private CognitoJwtConverter cognitoJwtConverter;

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(getAllowedOrigins());
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private List<String> getAllowedOrigins() {
        List<String> activeProfiles = Arrays.asList(environment.getActiveProfiles());

        if (activeProfiles.contains("prod")) {
            return Arrays.asList(
                    "https://shumelahire.co.za",
                    "https://www.shumelahire.co.za",
                    "https://*.shumelahire.co.za"
            );
        } else {
            return Arrays.asList(
                    "https://dev.shumelahire.co.za",
                    "https://*.dev.shumelahire.co.za",
                    "https://*.shumelahire.co.za",
                    "http://localhost:3000"
            );
        }
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .authorizeHttpRequests(authz -> authz
                // Executives are view-only. First, so no later rule can let a write through.
                .requestMatchers(new ViewOnlyRoleMatcher()).denyAll()

                // Error endpoint (forwarded by servlet container on unhandled exceptions)
                .requestMatchers(new AntPathRequestMatcher("/error")).permitAll()

                // Public endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/auth/me")).authenticated()
                .requestMatchers(new AntPathRequestMatcher("/api/auth/**")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/public/**")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/health")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/lookups/**")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/swagger-ui/**"), new AntPathRequestMatcher("/v3/api-docs/**")).permitAll()

                // Public job ads (careers portal)
                .requestMatchers(new AntPathRequestMatcher("/api/ads", "GET")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/ads/*", "GET")).permitAll()

                // Actuator
                .requestMatchers(new AntPathRequestMatcher("/actuator/health")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/actuator/**")).hasRole("ADMIN")

                // Platform admin endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/platform/**")).hasRole("PLATFORM_OWNER")

                // Admin endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/admin/**")).hasRole("ADMIN")
                // Contract clause library maintenance — must match ContractTemplateController's
                // own @PreAuthorize exactly, or this URL rule silently overrides it.
                .requestMatchers(new AntPathRequestMatcher("/api/contract-templates/**")).hasAnyRole("ADMIN", "HR_MANAGER")
                // Email template library — must match EmailTemplateController's own @PreAuthorize
                // exactly, or this URL rule silently overrides it.
                .requestMatchers(new AntPathRequestMatcher("/api/email-templates/**")).hasAnyRole("ADMIN", "HR_MANAGER")
                // The per-entity audit lookup backs the audit trail shown on a record (e.g. a
                // requisition), so the roles that work the record must be able to read it. This must
                // stay ahead of the broad rule below, which otherwise refuses them before the
                // controller's own @PreAuthorize is ever consulted. The wider audit endpoints —
                // /all, /user, /action, /range — remain admin-only.
                .requestMatchers(new AntPathRequestMatcher("/api/audit/entity/**", "GET"))
                    .hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER")
                .requestMatchers(new AntPathRequestMatcher("/api/audit/**")).hasAnyRole("ADMIN", "HR_MANAGER")
                .requestMatchers(new AntPathRequestMatcher("/api/users/manage/**")).hasAnyRole("ADMIN", "HR_MANAGER")

                // Executive endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/executive/**")).hasAnyRole("ADMIN", "EXECUTIVE")

                // Requisition endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/requisitions/*/approve")).hasAnyRole("ADMIN", "HR_MANAGER")
                .requestMatchers(new AntPathRequestMatcher("/api/requisitions/*/reject")).hasAnyRole("ADMIN", "HR_MANAGER")
                // RECRUITER raises and progresses requisitions; the method-level @PreAuthorize on
                // RequisitionController narrows delete and verification-requirements further.
                .requestMatchers(new AntPathRequestMatcher("/api/requisitions/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "EXECUTIVE", "HR_ADMINISTRATOR")

                // Job profile library endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/job-profiles/*/archive")).hasAnyRole("ADMIN", "HR_MANAGER")
                .requestMatchers(new AntPathRequestMatcher("/api/job-profiles/*/reactivate")).hasAnyRole("ADMIN", "HR_MANAGER")
                .requestMatchers(new AntPathRequestMatcher("/api/job-profiles/**")).hasAnyRole("ADMIN", "HR_MANAGER", "LINE_MANAGER", "HIRING_MANAGER", "RECRUITER", "EXECUTIVE")

                // HR Manager endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/job-postings/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR")
                .requestMatchers(new AntPathRequestMatcher("/api/analytics/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "EXECUTIVE")

                // Interview endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/interviews/assigned/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER")
                .requestMatchers(new AntPathRequestMatcher("/api/interviews/application/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER", "APPLICANT", "EMPLOYEE", "HR_ADMINISTRATOR")
                .requestMatchers(new AntPathRequestMatcher("/api/interviews/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER", "HR_ADMINISTRATOR")
                // Register #118. INTERVIEWER is admitted here because raising and withdrawing a
                // request is theirs; the queue and accept/decline narrow it at the method level.
                .requestMatchers(new AntPathRequestMatcher("/api/reschedule-requests/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER", "HR_ADMINISTRATOR")

                // Application management endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/applications/manage/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR")
                .requestMatchers(new AntPathRequestMatcher("/api/applications/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER", "EXECUTIVE", "APPLICANT", "EMPLOYEE", "HR_ADMINISTRATOR")
                .requestMatchers(new AntPathRequestMatcher("/api/psychometric-consent/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER")
                .requestMatchers(new AntPathRequestMatcher("/api/applicants/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "APPLICANT", "EMPLOYEE", "HR_ADMINISTRATOR")

                // Internal jobs
                .requestMatchers(new AntPathRequestMatcher("/api/internal/jobs/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER", "EMPLOYEE", "EXECUTIVE", "HR_ADMINISTRATOR")

                // E-Signature endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/esignature/webhook")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/esignature/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HR_ADMINISTRATOR")

                // Integration endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/integrations/ms-teams/webhook")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/integrations/**")).hasAnyRole("ADMIN", "HR_MANAGER")

                // Offer endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/offers/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "APPLICANT", "EMPLOYEE", "HR_ADMINISTRATOR")

                // Agency endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/agencies/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER")

                // AI endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/ai/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "INTERVIEWER")

                // LinkedIn Social endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/linkedin/social/auth/callback")).permitAll()
                .requestMatchers(new AntPathRequestMatcher("/api/linkedin/social/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HR_ADMINISTRATOR")

                // Job board endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/job-boards/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HR_ADMINISTRATOR")

                // Salary recommendation endpoints
                // Method-level annotations narrow approve/reject/return to ADMIN and HR_MANAGER.
                // This rule must stay wide enough for them, or it silently overrides the annotation.
                .requestMatchers(new AntPathRequestMatcher("/api/salary-recommendations/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "EXECUTIVE")

                // Vacancy report endpoints. HIRING_MANAGER is included for the Shortlist Pack
                // download specifically — the stricter demographics/pdf override (ADMIN,
                // HR_MANAGER only) stays correctly narrower at the method level regardless. This
                // rule runs BEFORE @PreAuthorize and silently overrides it, the same shape as
                // issue #191 on /api/shortlisting — PR #430 added HIRING_MANAGER to the method
                // annotation alone and the download still 403'd, because of exactly this rule.
                .requestMatchers(new AntPathRequestMatcher("/api/vacancy-reports/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER")

                // Job ad template endpoints. Previously absent entirely, which meant every
                // request fell through to the generic "/api/**" -> authenticated() rule further
                // down — any authenticated user of any role, including APPLICANT, could reach
                // this controller. HIRING_MANAGER is included deliberately (commit 520e55a) so a
                // hiring manager can pick pre-approved ad copy for their own posting; the other
                // three roles match JobAdTemplateController's own class-level @PreAuthorize.
                .requestMatchers(new AntPathRequestMatcher("/api/job-templates/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR")

                // Register #139: the tenant's reference lists (job grades, departments, work
                // locations, contract types, sourcing channels). Stated explicitly rather than
                // left to fall through to "/api/**" -> authenticated(), which the job-templates
                // note above records as having let any authenticated role — APPLICANT included —
                // reach a controller. Reading a list is open to everyone who fills in a form; the
                // write endpoints narrow to ADMIN/HR_MANAGER at the method level, which this rule
                // must stay wide enough not to override.
                .requestMatchers(new AntPathRequestMatcher("/api/reference-lists/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR")

                // CV upload. APPLICANT is included so a candidate can attach their own CV;
                // the controller restricts them to their own record, since a supplied applicantId
                // would otherwise let anyone attach a document to somebody else's file.
                .requestMatchers(new AntPathRequestMatcher("/api/cv/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "APPLICANT")

                // Shortlisting endpoints. HIRING_MANAGER is included deliberately: a hiring
                // manager owns the shortlist for their own vacancy, including running the
                // threshold. Note this rule runs BEFORE the @PreAuthorize annotations on
                // ShortlistingController and silently overrides them — omitting a role here
                // makes the annotation a lie (issue #191). Change both together.
                .requestMatchers(new AntPathRequestMatcher("/api/shortlisting/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER")

                // Talent pool endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/talent-pools/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER")

                // Compliance endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/compliance/**")).hasAnyRole("ADMIN", "HR_MANAGER", "EXECUTIVE")

                // General authenticated endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/**")).authenticated()

                .anyRequest().denyAll()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .jwtAuthenticationConverter(cognitoJwtConverter)
                )
            );

        http.addFilterBefore(new TenantResolutionFilter(tenantRepository, environment), UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterAfter(cognitoUserProvisioningFilter, BearerTokenAuthenticationFilter.class);

        return http.build();
    }

    /**
     * Prevent CognitoUserProvisioningFilter from being auto-registered as a servlet filter
     * by Spring Boot. It is already registered in the Spring Security filter chain via
     * addFilterAfter() above. Double-registration causes a NullPointerException during
     * Tomcat filter init because the servlet container tries to init it before Spring
     * has fully wired GenericFilterBean's logger.
     */
    @Bean
    public FilterRegistrationBean<CognitoUserProvisioningFilter> disableCognitoFilterAutoRegistration(
            CognitoUserProvisioningFilter filter) {
        FilterRegistrationBean<CognitoUserProvisioningFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * Prevent RateLimitFilter from being auto-registered as a servlet filter.
     * Same reason as above — it is already in the Spring Security filter chain
     * via addFilterBefore(). Auto-registration as a servlet filter causes it to
     * run before the security chain, and OncePerRequestFilter then skips it
     * inside the security chain, changing the intended filter execution order.
     */
    @Bean
    public FilterRegistrationBean<RateLimitFilter> disableRateLimitFilterAutoRegistration(
            RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
