package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #53: {@code recordView} is two deliberately different mechanisms — an unconditional
 * {@code lastViewedAt}/{@code lastViewedByName} stamp on every call, and a debounced
 * {@code AuditLogService} entry that only fires for a genuinely new viewer or once the debounce
 * window has elapsed. These pin both halves, plus that a failure anywhere inside this method never
 * escapes it — the whole point of calling it after a read has already succeeded.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationServiceViewTrackingTest {

    private static final String APP_ID = "app-1";

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private NotificationService notificationService;

    private ApplicationService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationService(applicationRepository, applicantRepository, auditLogService, notificationService);
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Application application() {
        Application a = new Application();
        a.setId(APP_ID);
        return a;
    }

    @Test
    @DisplayName("First view stamps lastViewedAt/lastViewedByName and writes an audit entry")
    void firstViewStampsAndAudits() {
        Application app = application();
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(app));

        service.recordView(APP_ID, "user-1", "Thandi Nkosi");

        assertNotNull(app.getLastViewedAt());
        assertEquals("user-1", app.getLastViewedByUserId());
        assertEquals("Thandi Nkosi", app.getLastViewedByName());
        verify(auditLogService).logUserAction(eq("user-1"), eq("APPLICATION_VIEWED"), eq("APPLICATION"),
                eq(APP_ID), anyString());
    }

    @Test
    @DisplayName("The same viewer re-opening within the debounce window updates the stamp but not the audit trail")
    void sameViewerWithinWindowDoesNotReaudit() {
        Application app = application();
        app.setLastViewedAt(LocalDateTime.now().minusMinutes(2));
        app.setLastViewedByUserId("user-1");
        app.setLastViewedByName("Thandi Nkosi");
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(app));

        service.recordView(APP_ID, "user-1", "Thandi Nkosi");

        assertTrue(app.getLastViewedAt().isAfter(LocalDateTime.now().minusMinutes(1)),
                "the stamp still moves forward even when nothing else changes");
        verify(auditLogService, never()).logUserAction(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A different viewer within the debounce window still writes a new audit entry")
    void differentViewerWithinWindowStillAudits() {
        Application app = application();
        app.setLastViewedAt(LocalDateTime.now().minusMinutes(2));
        app.setLastViewedByUserId("user-1");
        app.setLastViewedByName("Thandi Nkosi");
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(app));

        service.recordView(APP_ID, "user-2", "Sipho Dlamini");

        assertEquals("user-2", app.getLastViewedByUserId());
        verify(auditLogService).logUserAction(eq("user-2"), eq("APPLICATION_VIEWED"), eq("APPLICATION"),
                eq(APP_ID), anyString());
    }

    @Test
    @DisplayName("The same viewer again after the debounce window has elapsed writes a new audit entry")
    void sameViewerAfterWindowElapsedStillAudits() {
        Application app = application();
        app.setLastViewedAt(LocalDateTime.now().minusMinutes(30));
        app.setLastViewedByUserId("user-1");
        app.setLastViewedByName("Thandi Nkosi");
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(app));

        service.recordView(APP_ID, "user-1", "Thandi Nkosi");

        verify(auditLogService, times(1)).logUserAction(eq("user-1"), eq("APPLICATION_VIEWED"), eq("APPLICATION"),
                eq(APP_ID), anyString());
    }

    @Test
    @DisplayName("A failure writing the audit entry still leaves the view stamp saved")
    void auditFailureDoesNotPreventTheStampFromSaving() {
        Application app = application();
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.of(app));
        doThrow(new RuntimeException("Dynamo unavailable"))
                .when(auditLogService).logUserAction(anyString(), anyString(), anyString(), anyString(), anyString());

        service.recordView(APP_ID, "user-1", "Thandi Nkosi");

        verify(applicationRepository).save(app);
        assertNotNull(app.getLastViewedAt());
    }

    @Test
    @DisplayName("A missing application does not throw back to the caller")
    void missingApplicationDoesNotThrow() {
        when(applicationRepository.findById(APP_ID)).thenReturn(Optional.empty());

        service.recordView(APP_ID, "user-1", "Thandi Nkosi");

        verify(applicationRepository, never()).save(any());
    }
}
