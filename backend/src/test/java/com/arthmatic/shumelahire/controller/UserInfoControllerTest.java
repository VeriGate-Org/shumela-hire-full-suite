package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * Register #125: the sign-off chain's new "Executive Approver" picker reuses
 * {@code GET /api/auth/interviewers} (the same shared "who holds role X" endpoint
 * {@code useHiringManagers}/{@code useHrManagers} already read), so EXECUTIVE must appear in its
 * role filter alongside the four roles already there.
 */
@ExtendWith(MockitoExtension.class)
class UserInfoControllerTest {

    @Mock
    private UserDataRepository userRepository;

    @InjectMocks
    private UserInfoController controller;

    private User user(String id, User.Role role) {
        User user = new User();
        user.setId(id);
        user.setFirstName("First");
        user.setLastName("Last");
        user.setEmail(id + "@example.com");
        user.setRole(role);
        return user;
    }

    @Test
    @DisplayName("getInterviewers includes EXECUTIVE rows alongside the existing four roles")
    void includesExecutiveRows() {
        when(userRepository.findAll()).thenReturn(List.of(
                user("exec-1", User.Role.EXECUTIVE),
                user("hm-1", User.Role.HIRING_MANAGER),
                user("applicant-1", User.Role.APPLICANT)
        ));

        @SuppressWarnings("unchecked")
        ResponseEntity<List<Map<String, Object>>> response =
                (ResponseEntity<List<Map<String, Object>>>) (ResponseEntity<?>) controller.getInterviewers();
        List<Map<String, Object>> rows = response.getBody();

        assertEquals(2, rows.size());
        assertEquals("Executive", rows.stream().filter(r -> r.get("id").equals("exec-1")).findFirst().get().get("role"));
    }
}
