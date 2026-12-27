package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.JobPostingService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deleting a job posting, exercised through the real argument resolvers.
 *
 * <p>Register #126 flagged this as <b>unverified</b> and said to reproduce it before calling it a
 * bug. This is that reproduction, and it confirms it: {@code deleteJobPosting} declares
 * {@code @RequestParam String deletedBy}, while both callers on the job-postings page send
 * {@code deletedBy} in a <em>JSON body</em> with no query string at all. The request is rejected
 * at binding — the service is never reached — so posting deletion has been failing for every user
 * on both the single and bulk paths.
 *
 * <p>Unlike the multipart case in {@link DocumentLibraryUploadBindingTest}, this one <b>does</b>
 * reproduce under MockMvc: nothing about a query parameter depends on the servlet container, so
 * the failure is environment-independent and was always present.
 *
 * <p>The fix is on the controller rather than the two call sites. A body on a {@code DELETE} is
 * ill-defined and some intermediaries drop it, so the actor belongs in the query string — and the
 * identity should not be client-asserted in the first place. {@code deletedBy} is now optional and
 * the actor is resolved from the authenticated principal, matching how every other mutation in this
 * controller attributes its action.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobPostingDeleteBindingTest {

    @Mock private JobPostingService jobPostingService;
    @Mock private ActorResolver actorResolver;

    @InjectMocks private JobPostingController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        // The controller resolves the actor from the principal; standaloneSetup supplies none, so
        // the resolver legitimately finds nothing and the supplied value is the fallback.
        when(actorResolver.userId(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.Optional.empty());
    }

    @Test
    @DisplayName("A delete carrying deletedBy in a JSON body is accepted, not rejected at binding")
    void deleteWithBodyOnlyIsAccepted() throws Exception {
        // Exactly what job-postings/page.tsx sends today.
        mockMvc.perform(delete("/api/job-postings/posting-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deletedBy\":\"user-42\"}"))
                .andExpect(status().isNoContent());

        // The actor is null here because standaloneSetup carries no principal and the body is
        // (correctly) not bound to a query parameter. In a real request the resolver supplies it;
        // what matters for this test is that the call reaches the service at all.
        verify(jobPostingService).deleteJobPosting(anyString(), any());
    }

    @Test
    @DisplayName("A delete with no actor at all still reaches the service rather than 400ing")
    void deleteWithNoActorIsAccepted() throws Exception {
        mockMvc.perform(delete("/api/job-postings/posting-1"))
                .andExpect(status().isNoContent());

        verify(jobPostingService).deleteJobPosting(anyString(), any());
    }

    @Test
    @DisplayName("A delete still refuses when the service refuses — binding is loosened, not the rule")
    void serviceRefusalStillSurfaces() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalStateException("Cannot delete a published posting"))
                .when(jobPostingService).deleteJobPosting(anyString(), any());

        mockMvc.perform(delete("/api/job-postings/posting-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deletedBy\":\"user-42\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("An explicit deletedBy query parameter still works, for any caller already sending one")
    void queryParameterStillBinds() throws Exception {
        mockMvc.perform(delete("/api/job-postings/posting-1").param("deletedBy", "user-42"))
                .andExpect(status().isNoContent());

        verify(jobPostingService).deleteJobPosting("posting-1", "user-42");
        verify(jobPostingService, never()).deleteJobPosting("posting-1", null);
    }
}
