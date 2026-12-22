package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.dto.ReportScheduleResponse;
import com.arthmatic.shumelahire.entity.ReportSchedule;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.ReportScheduleRunner;
import com.arthmatic.shumelahire.service.ReportScheduleService;
import org.junit.jupiter.api.AfterEach;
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

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #65: {@code runScheduleNow} used to record success purely from
 * {@code incrementRunCount} succeeding — an unrelated side effect — without ever attempting
 * delivery. These pin that it now goes through {@link ReportScheduleRunner}, the same path the
 * cron sweep uses, so a missing email channel is reported honestly instead of as a success.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReportingControllerRunScheduleNowTest {

    @Mock private ReportScheduleService reportScheduleService;
    @Mock private ReportScheduleRunner reportScheduleRunner;
    @Mock private TenantDataRepository tenantRepository;

    @InjectMocks
    private ReportingController controller;

    private ReportSchedule schedule;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        schedule = new ReportSchedule();
        schedule.setId("s1");
        schedule.setReportId("report-1");
        schedule.setReportName("Time to hire");
        schedule.setFrequency(ReportSchedule.Frequency.WEEKLY);
        when(reportScheduleService.findEntity("s1")).thenReturn(Optional.of(schedule));
        when(tenantRepository.findById("idc")).thenReturn(Optional.of(new Tenant()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("runScheduleNow calls the real runner rather than faking success from incrementRunCount")
    void goesThroughTheRealDeliveryPath() {
        controller.runScheduleNow("s1");

        ArgumentCaptor<ReportScheduleResponse> captor = ArgumentCaptor.forClass(ReportScheduleResponse.class);
        verify(reportScheduleRunner).runOne(captor.capture(), any());
        assertEquals("s1", captor.getValue().getId());
    }

    @Test
    @DisplayName("never records success by itself — recording the outcome is the runner's job")
    void doesNotRecordRunDirectly() {
        controller.runScheduleNow("s1");

        verify(reportScheduleService, never()).recordRun(any(), any(Boolean.class), any());
    }

    @Test
    @DisplayName("an unknown schedule id is a 400, not a silent no-op success")
    void unknownScheduleIsRejected() {
        when(reportScheduleService.findEntity("missing")).thenReturn(Optional.empty());

        var response = controller.runScheduleNow("missing");

        assertEquals(400, response.getStatusCode().value());
        verify(reportScheduleRunner, never()).runOne(any(), any());
    }
}
