package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.BackgroundCheck;
import com.arthmatic.shumelahire.entity.BackgroundCheckType;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.BackgroundCheckService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #58: {@code initiateCheck} accepted any non-empty list of strings as {@code checkTypes}
 * — a typo or a stale client value would be stored and submitted to the provider verbatim, because
 * the 12 valid codes lived only as display data inside {@code DotsAfricaService.CHECK_TYPES},
 * never checked against. These pin the fix: a request is now validated against the closed
 * {@link BackgroundCheckType} set before it ever reaches the service.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BackgroundCheckInitiateValidationTest {

    @Mock
    private BackgroundCheckService backgroundCheckService;

    @Mock
    private ActorResolver actorResolver;

    @InjectMocks
    private BackgroundCheckController controller;

    private final Authentication authentication = org.mockito.Mockito.mock(Authentication.class);

    @BeforeEach
    void setUp() {
        when(actorResolver.actingUserId(any())).thenReturn("42");
    }

    private Map<String, Object> request(Object checkTypes) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("candidateName", "John Smith");
        body.put("candidateEmail", "john@example.com");
        body.put("checkTypes", checkTypes);
        return body;
    }

    @Test
    @DisplayName("A known, valid check type is accepted and reaches the service as an enum")
    void validCheckTypeIsAccepted() {
        when(backgroundCheckService.initiateCheck(any(), any(), any(), any(), any()))
                .thenReturn(new BackgroundCheck());

        ResponseEntity<BackgroundCheck> response = controller.initiateCheck(
                authentication, "app-1", request(List.of("ID_VERIFICATION", "CRIMINAL_CHECK")));

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BackgroundCheckType>> captor = ArgumentCaptor.forClass(List.class);
        verify(backgroundCheckService).initiateCheck(
                anyString(), anyString(), anyString(), captor.capture(), anyString());
        assertEquals(List.of(BackgroundCheckType.ID_VERIFICATION, BackgroundCheckType.CRIMINAL_CHECK), captor.getValue());
    }

    @Test
    @DisplayName("An unknown check-type string is rejected rather than stored and submitted verbatim")
    void unknownCheckTypeIsRejected() {
        ResponseEntity<BackgroundCheck> response = controller.initiateCheck(
                authentication, "app-1", request(List.of("ID_VERIFICATION", "SOMETHING_MADE_UP")));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(backgroundCheckService, never()).initiateCheck(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A typo'd check type (wrong case) is rejected, not silently accepted")
    void caseMismatchIsRejected() {
        ResponseEntity<BackgroundCheck> response = controller.initiateCheck(
                authentication, "app-1", request(List.of("id_verification")));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(backgroundCheckService, never()).initiateCheck(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("An empty check-types list is still rejected, unchanged from before")
    void emptyCheckTypesIsRejected() {
        ResponseEntity<BackgroundCheck> response = controller.initiateCheck(
                authentication, "app-1", request(List.of()));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(backgroundCheckService, never()).initiateCheck(any(), any(), any(), any(), any());
    }
}
