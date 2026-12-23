package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatusStageRepairServiceTest {

    private final ApplicationDataRepository repository = mock(ApplicationDataRepository.class);
    private final StatusStageRepairService service =
            new StatusStageRepairService(repository, mock(AuditLogService.class));

    private final Application movedOnBoard = application(ApplicationStatus.SUBMITTED, PipelineStage.PANEL_INTERVIEW);
    private final Application rejectedOnBoard = application(ApplicationStatus.SCREENING, PipelineStage.REJECTED);
    private final Application bulkRejected = application(ApplicationStatus.REJECTED, PipelineStage.PHONE_SCREENING);
    private final Application bulkAdvanced = application(ApplicationStatus.OFFERED, PipelineStage.APPLICATION_RECEIVED);
    private final Application bulkHired = application(ApplicationStatus.HIRED, PipelineStage.REFERENCE_CHECK);
    private final Application fine = application(ApplicationStatus.INTERVIEW_COMPLETED, PipelineStage.FINAL_INTERVIEW);

    @BeforeEach
    void setUp() {
        List<Application> all = List.of(movedOnBoard, rejectedOnBoard, bulkRejected, bulkAdvanced, bulkHired, fine);
        when(repository.findByStatusOrderBySubmittedAtDesc(any())).thenAnswer(call ->
                all.stream().filter(each -> each.getStatus() == call.getArgument(0)).toList());
    }

    @Test
    @DisplayName("Without apply it only reports")
    void previewChangesNothing() {
        var result = service.repair(false, "admin");
        assertEquals(3, result.corrected().size());
        assertEquals(2, result.needsDecision().size());
        assertEquals(ApplicationStatus.SUBMITTED, movedOnBoard.getStatus());
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Corrects what has one safe answer, leaves the rest, and has nothing to do twice")
    void applyCorrectsOnlyTheSafeOnes() {
        service.repair(true, "admin");

        assertEquals(ApplicationStatus.INTERVIEW_SCHEDULED, movedOnBoard.getStatus());
        assertEquals(PipelineStage.PANEL_INTERVIEW, movedOnBoard.getPipelineStage());
        assertEquals(ApplicationStatus.REJECTED, rejectedOnBoard.getStatus());
        assertEquals(PipelineStage.REJECTED, bulkRejected.getPipelineStage());
        // Advancing these stages would skip the interview and verification rules.
        assertEquals(PipelineStage.APPLICATION_RECEIVED, bulkAdvanced.getPipelineStage());
        assertEquals(ApplicationStatus.HIRED, bulkHired.getStatus());
        assertEquals(PipelineStage.REFERENCE_CHECK, bulkHired.getPipelineStage());
        verify(repository, times(3)).save(any());

        assertEquals(0, service.repair(true, "admin").corrected().size());
    }

    private static Application application(ApplicationStatus status, PipelineStage stage) {
        Application application = new Application();
        application.setId(status + "-" + stage);
        application.setStatus(status);
        application.setPipelineStage(stage);
        return application;
    }
}
