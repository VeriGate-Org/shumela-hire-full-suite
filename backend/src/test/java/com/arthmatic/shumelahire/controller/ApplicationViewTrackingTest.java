package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.ApplicantService;
import com.arthmatic.shumelahire.service.ApplicationDocumentService;
import com.arthmatic.shumelahire.service.ApplicationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #53: {@code GET /{id}} must still return the record even though it now also records a
 * view — a failure recording the view (or, here, {@code recordView} itself throwing despite its
 * own internal swallowing — belt and suspenders) must never turn a successful read into a 500.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationViewTrackingTest {

    private static final String APP_ID = "app-1";

    @Mock
    private ApplicationService applicationService;

    @Mock
    private DocumentDataRepository documentRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private ApplicantService applicantService;

    @Mock
    private ActorResolver actorResolver;

    @Mock
    private ApplicationDocumentService applicationDocumentService;

    @Mock
    private Authentication authentication;

    @InjectMocks
    private ApplicationController controller;

    @Test
    @DisplayName("GET /{id} records a view with the resolved actor after building the response")
    void getApplicationRecordsViewWithResolvedActor() {
        ApplicationResponse response = new ApplicationResponse();
        when(applicationService.getApplication(APP_ID)).thenReturn(response);
        when(actorResolver.userId(authentication)).thenReturn(Optional.of("user-1"));
        when(actorResolver.userName(authentication)).thenReturn("Thandi Nkosi");

        ResponseEntity<?> result = controller.getApplication(APP_ID, authentication);

        assertEquals(HttpStatus.OK, result.getStatusCode());
        assertEquals(response, result.getBody());
        verify(applicationService).recordView(APP_ID, "user-1", "Thandi Nkosi");
    }

    @Test
    @DisplayName("A read still succeeds even if recordView itself throws — belt and suspenders beyond recordView's own swallowing")
    void readSucceedsEvenIfRecordViewThrows() {
        ApplicationResponse response = new ApplicationResponse();
        when(applicationService.getApplication(APP_ID)).thenReturn(response);
        when(actorResolver.userId(authentication)).thenReturn(Optional.of("user-1"));
        when(actorResolver.userName(authentication)).thenReturn("Thandi Nkosi");
        doThrow(new RuntimeException("should never happen, but must not break the read"))
                .when(applicationService).recordView(any(), any(), any());

        ResponseEntity<?> result = controller.getApplication(APP_ID, authentication);

        assertEquals(HttpStatus.OK, result.getStatusCode());
        assertEquals(response, result.getBody());
    }
}
