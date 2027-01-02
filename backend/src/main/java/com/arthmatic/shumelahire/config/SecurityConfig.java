package com.arthmatic.shumelahire.config;

import com.arthmatic.shumelahire.config.tenant.TenantResolutionFilter;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.security.JwtAuthenticationFilter;
import com.arthmatic.shumelahire.security.JwtAuthenticationEntryPoint;
import com.arthmatic.shumelahire.security.RateLimitFilter;
import com.arthmatic.shumelahire.service.CustomUserDetailsService;
import com.arthmatic.shumelahire.security.ViewOnlyRoleMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Security configuration for local development.
 * Uses custom JWT filter with locally issued tokens.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@Profile({"dev", "test"})
public class SecurityConfig {

    @Autowired
    private CustomUserDetailsService userDetailsService;

    @Autowired
    private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private RateLimitFilter rateLimitFilter;

    @Autowired
    private TenantDataRepository tenantRepository;

    @Autowired
    private Environment environment;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder);
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(Arrays.asList(
                "http://localhost:3000",
                "http://localhost:3001",
                "http://*.localhost:3000"
        ));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .exceptionHandling(exception -> exception
                .authenticationEntryPoint(jwtAuthenticationEntryPoint)
            )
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
                .requestMatchers(new AntPathRequestMatcher("/api/applicants/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "APPLICANT", "EMPLOYEE", "HR_ADMINISTRATOR")

                // Psychometric assessment consent — the /applications/{id}/psychometric-consent read/create
                // paths are already covered by the /api/applications/** rule above; this top-level path is
                // only for PATCH /api/psychometric-consent/{id}, which is not.
                .requestMatchers(new AntPathRequestMatcher("/api/psychometric-consent/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER")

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

                // Agency endpoints — method-level @PreAuthorize handles fine-grained access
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

                // Job ad template endpoints. HIRING_MANAGER added deliberately in commit 520e55a
                // so a hiring manager can pick pre-approved ad copy for their own posting — this
                // rule must stay wide enough to admit it, same reason as the vacancy-reports note
                // above.
                .requestMatchers(new AntPathRequestMatcher("/api/job-templates/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR")

                // Register #139: the tenant's reference lists. Must stay identical to the rule in
                // CognitoSecurityConfig — HrAdministratorAuthorisationTest compares the two configs
                // path for path, and caught this rule existing in only one of them, which would
                // have meant dev and prod disagreeing about who can reach it.
                .requestMatchers(new AntPathRequestMatcher("/api/reference-lists/**")).hasAnyRole("ADMIN", "HR_MANAGER", "RECRUITER", "HIRING_MANAGER", "HR_ADMINISTRATOR")

                // Document template endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/document-templates/**")).hasAnyRole("ADMIN", "HR_MANAGER")

                // General authenticated endpoints
                .requestMatchers(new AntPathRequestMatcher("/api/**")).authenticated()

                .anyRequest().denyAll()
            );

        http.addFilterBefore(new TenantResolutionFilter(tenantRepository, environment), UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        http.authenticationProvider(authenticationProvider());

        return http.build();
    }
}
