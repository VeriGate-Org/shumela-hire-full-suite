package com.arthmatic.shumelahire.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Matches the requests an Executive may not make: anything that changes a record.
 *
 * <p>Executives are view-only. This is one rule at the front of the security chain, rather than an
 * edit to each controller, so that an endpoint with a broad role list, or none, or one added later,
 * is covered too. Both security configurations deny whatever this matches.
 *
 * <p>Somebody who also holds another staff role keeps what that role allows. EMPLOYEE and APPLICANT
 * do not count: they are held alongside a job, not instead of one.
 */
public class ViewOnlyRoleMatcher implements RequestMatcher {

    private static final String VIEW_ONLY = "ROLE_EXECUTIVE";

    private static final Set<String> NOT_ANOTHER_STAFF_ROLE =
            Set.of(VIEW_ONLY, "ROLE_EMPLOYEE", "ROLE_APPLICANT");

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    /** Their own account, and reports that are generated and returned without being saved. */
    private static final List<RequestMatcher> ALLOWED = List.of(
            new AntPathRequestMatcher("/api/auth/**"),
            new AntPathRequestMatcher("/api/public/**"),
            new AntPathRequestMatcher("/api/notifications/**"),
            new AntPathRequestMatcher("/api/user/preferences"),
            new AntPathRequestMatcher("/api/devices/**"),
            new AntPathRequestMatcher("/api/company-documents/*/acknowledge"),
            new AntPathRequestMatcher("/api/analytics/reports/*"),
            new AntPathRequestMatcher("/api/reports/custom/csv"),
            new AntPathRequestMatcher("/api/reports/bulk/zip"));

    @Override
    public boolean matches(HttpServletRequest request) {
        return !READS.contains(request.getMethod())
                && isViewOnly(SecurityContextHolder.getContext().getAuthentication())
                && ALLOWED.stream().noneMatch(allowed -> allowed.matches(request));
    }

    private static boolean isViewOnly(Authentication authentication) {
        if (authentication == null) {
            return false;
        }
        Set<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority != null && authority.startsWith("ROLE_"))
                .collect(Collectors.toSet());
        return roles.contains(VIEW_ONLY) && NOT_ANOTHER_STAFF_ROLE.containsAll(roles);
    }
}
