package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ReportExportJobResponse;
import com.arthmatic.shumelahire.dto.ReportExportRequest;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.ExportStatus;
import com.arthmatic.shumelahire.entity.ReportExportJob;
import com.arthmatic.shumelahire.entity.StandardReportType;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.ReportExportJobDataRepository;
import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #64: {@code queueExport} used to mark every job COMPLETED with a fabricated file
 * regardless of {@code reportType}/{@code format}. These pin the real behaviour: a supported
 * report type and CSV format produce real content; anything else fails honestly.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReportExportServiceTest {

    @Mock private ReportExportJobDataRepository exportJobRepository;
    @Mock private EmployeeDataRepository employeeRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private StandardExtractService standardExtractService;

    @InjectMocks
    private ReportExportService service;

    private Employee requester;

    @BeforeEach
    void setUp() {
        requester = new Employee();
        requester.setId("emp-1");
        when(employeeRepository.findById("emp-1")).thenReturn(Optional.of(requester));
        when(exportJobRepository.save(any(ReportExportJob.class))).thenAnswer(c -> {
            ReportExportJob job = c.getArgument(0);
            if (job.getId() == null) {
                job.setId("job-1");
            }
            return job;
        });
    }

    private ReportExportRequest request(String reportType, String format) {
        ReportExportRequest r = new ReportExportRequest();
        r.setReportType(reportType);
        r.setFormat(format);
        r.setRequestedBy("emp-1");
        return r;
    }

    @Test
    void supportedReportTypeAndCsvFormatProducesRealCompletedContent() {
        when(standardExtractService.generate(StandardReportType.EMPLOYEE_ROSTER))
                .thenReturn("Employee Number,Full Name\n\"E001\",\"Thabo Nkosi\"\n");

        ReportExportJobResponse response = service.queueExport(request("EMPLOYEE_ROSTER", "CSV"));

        assertEquals("COMPLETED", response.getStatus());
        assertEquals("/api/reports/export/jobs/job-1/download", response.getFileUrl());
        assertTrue(response.getFileSize() > 0);

        ArgumentCaptor<ReportExportJob> captor = ArgumentCaptor.forClass(ReportExportJob.class);
        verify(exportJobRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        ReportExportJob saved = captor.getValue();
        assertEquals(ExportStatus.COMPLETED, saved.getStatus());
        assertTrue(saved.getFileContent().contains("Thabo Nkosi"));
    }

    @Test
    void unsupportedFormatFailsHonestlyInsteadOfFakingSuccess() {
        ReportExportJobResponse response = service.queueExport(request("EMPLOYEE_ROSTER", "PDF"));

        assertEquals("FAILED", response.getStatus());
        assertNull(response.getFileUrl());
        verifyNoFakeFile();
    }

    @Test
    void unknownReportTypeFailsHonestlyInsteadOfFakingSuccess() {
        ReportExportJobResponse response = service.queueExport(request("PAYROLL_SUMMARY", "CSV"));

        assertEquals("FAILED", response.getStatus());
        assertNull(response.getFileUrl());
    }

    @Test
    void unknownEmployeeIsRejectedBeforeQueueing() {
        ReportExportRequest req = request("EMPLOYEE_ROSTER", "CSV");
        req.setRequestedBy("not-a-real-employee");

        assertThrows(IllegalArgumentException.class, () -> service.queueExport(req));
    }

    private void verifyNoFakeFile() {
        ArgumentCaptor<ReportExportJob> captor = ArgumentCaptor.forClass(ReportExportJob.class);
        verify(exportJobRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        assertNull(captor.getValue().getFileUrl());
    }
}
