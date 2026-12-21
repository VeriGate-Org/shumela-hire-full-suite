package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.JobPostingService;
import com.arthmatic.shumelahire.service.RequisitionPublishingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Approve and Reject are offered to, and recorded against, the person who is signed in. */
class JobPostingApprovalViewerTest {

    private final JobPostingService service = mock(JobPostingService.class);
    private final RequisitionPublishingService publishing = mock(RequisitionPublishingService.class);
    private final JobPostingController controller =
            new JobPostingController(service, new ActorResolver(mock(UserDataRepository.class)));

    private static Authentication signedInAs(String id, String role) {
        User user = new User();
        user.setId(id);
        return new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority(role)));
    }

    private boolean offeredApprove(Authentication viewer) {
        JobPostingResponse pending = mock(JobPostingResponse.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        pending.setCreatedBy("hr-1");
        pending.setSubmittedBy("hr-1");
        pending.setCanBeApproved(true);
        pending.setCanBeRejected(true);
        when(service.getJobPosting("p1")).thenReturn(pending);
        JobPostingResponse seen = (JobPostingResponse) controller.getJobPosting("p1", viewer).getBody();
        assertEquals(seen.isCanBeApproved(), seen.isCanBeRejected());
        return seen.isCanBeApproved();
    }

    @Test
    @DisplayName("only an HR Manager or Administrator who did not raise it is offered Approve")
    void approveOfferedToASecondPerson() {
        assertEquals(false, offeredApprove(signedInAs("hr-1", "ROLE_HR_MANAGER")));
        assertEquals(false, offeredApprove(signedInAs("rec-1", "ROLE_RECRUITER")));
        assertEquals(false, offeredApprove(signedInAs("ta-1", "ROLE_HIRING_MANAGER")));
        assertEquals(true, offeredApprove(signedInAs("hr-2", "ROLE_HR_MANAGER")));
        assertEquals(true, offeredApprove(signedInAs("admin-1", "ROLE_ADMIN")));
    }

    @Test
    @DisplayName("the approver recorded is the signed-in user")
    void approverIsTheSignedInUser() {
        ReflectionTestUtils.setField(controller, "requisitionPublishingService", publishing);
        Authentication viewer = signedInAs("hr-2", "ROLE_HR_MANAGER");

        controller.approveJobPosting("p1", "Looks right", viewer);

        verify(publishing).approve("p1", "hr-2", new ActorResolver(null).userName(viewer), "Looks right");
    }
}
