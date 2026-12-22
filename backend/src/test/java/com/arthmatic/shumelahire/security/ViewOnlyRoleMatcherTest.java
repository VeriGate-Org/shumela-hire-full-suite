package com.arthmatic.shumelahire.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Executives are view-only, everywhere. */
class ViewOnlyRoleMatcherTest {

    private final ViewOnlyRoleMatcher matcher = new ViewOnlyRoleMatcher();

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private boolean refused(String method, String path, String... roles) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "u", "x", AuthorityUtils.createAuthorityList(roles)));
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        return matcher.matches(request);
    }

    @Test
    @DisplayName("Every kind of write is refused, wherever it is")
    void writesAreRefused() {
        for (String path : List.of("/api/requisitions", "/api/requisitions/1/forward", "/api/reports",
                "/api/executive/planning/goals", "/api/performance/contracts/1/approve", "/api/anything/new")) {
            for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
                assertTrue(refused(method, path, "ROLE_EXECUTIVE"), method + " " + path);
            }
        }
        assertTrue(refused("POST", "/api/requisitions", "ROLE_EXECUTIVE", "ROLE_EMPLOYEE"));
    }

    @Test
    @DisplayName("Reading, their own account and report downloads still work")
    void readsAndOwnAccountAreAllowed() {
        assertFalse(refused("GET", "/api/requisitions/1", "ROLE_EXECUTIVE"));
        for (String path : List.of("/api/notifications/1/read", "/api/user/preferences", "/api/auth/logout",
                "/api/analytics/reports/EXECUTIVE_SUMMARY", "/api/reports/custom/csv", "/api/reports/bulk/zip")) {
            assertFalse(refused("POST", path, "ROLE_EXECUTIVE"), path);
        }
    }

    @Test
    @DisplayName("Nobody else is affected, including an Executive who also holds another staff role")
    void othersAreUnaffected() {
        for (String role : List.of("ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_RECRUITER", "ROLE_HIRING_MANAGER",
                "ROLE_LINE_MANAGER", "ROLE_EMPLOYEE")) {
            assertFalse(refused("POST", "/api/requisitions", role), role);
        }
        assertFalse(refused("POST", "/api/requisitions", "ROLE_EXECUTIVE", "ROLE_HR_MANAGER"));
        SecurityContextHolder.clearContext();
        assertFalse(matcher.matches(new MockHttpServletRequest("POST", "/api/requisitions")));
    }
}
