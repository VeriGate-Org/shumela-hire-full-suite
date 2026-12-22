package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ReportExportJobResponse;
import com.arthmatic.shumelahire.dto.ReportExportRequest;
import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.ReportExportJobDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Transactional
public class ReportExportService {

    private static final Logger logger = LoggerFactory.getLogger(ReportExportService.class);

    /** Register #64: nothing in this product generates a report in PDF or Excel yet — only CSV.
     *  Rejecting the other two honestly (FAILED, real reason) beats pretending to generate them. */
    private static final String SUPPORTED_FORMAT = "CSV";

    @Autowired
    private ReportExportJobDataRepository exportJobRepository;

    @Autowired
    private EmployeeDataRepository employeeRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private StandardExtractService standardExtractService;

    /**
     * Queue a new export job and generate it synchronously — these are CSV extracts over
     * tenant-scale data, not large enough to need an async worker. Register #64: this used to
     * mark every job COMPLETED with a fabricated file regardless of reportType/format; it now
     * either produces the real content or fails the job honestly with a reason.
     */
    public ReportExportJobResponse queueExport(ReportExportRequest request) {
        Employee requestedBy = employeeRepository.findById(request.getRequestedBy())
                .orElseThrow(() -> new IllegalArgumentException("Employee not found: " + request.getRequestedBy()));

        ReportExportJob job = new ReportExportJob();
        job.setReportType(request.getReportType());
        job.setFormat(ExportFormat.valueOf(request.getFormat()));
        job.setStatus(ExportStatus.QUEUED);
        job.setParameters(request.getParameters());
        job.setRequestedBy(requestedBy);

        ReportExportJob saved = exportJobRepository.save(job);
        logger.info("Report export job #{} queued: type={}, format={}", saved.getId(),
                saved.getReportType(), saved.getFormat());

        try {
            if (!SUPPORTED_FORMAT.equals(request.getFormat())) {
                throw new IllegalArgumentException(
                        request.getFormat() + " export is not available yet — only CSV is generated today.");
            }
            StandardReportType type = StandardReportType.valueOf(request.getReportType());
            String content = standardExtractService.generate(type);

            saved.setStatus(ExportStatus.COMPLETED);
            saved.setFileContent(content);
            saved.setFileUrl("/api/reports/export/jobs/" + saved.getId() + "/download");
            saved.setFileSize((long) content.getBytes(StandardCharsets.UTF_8).length);
            saved.setCompletedAt(LocalDateTime.now());
        } catch (IllegalArgumentException e) {
            saved.setStatus(ExportStatus.FAILED);
            saved.setErrorMessage(e.getMessage());
        }
        saved = exportJobRepository.save(saved);

        auditLogService.saveLog(requestedBy.getId(), "EXPORT", "REPORT_EXPORT",
                saved.getId(), "Exported report: " + saved.getReportType() + " as " + saved.getFormat()
                        + " (" + saved.getStatus() + ")");

        return ReportExportJobResponse.fromEntity(saved);
    }

    /** Raw file content + metadata for the download endpoint — never returned on the list/get DTOs. */
    @Transactional(readOnly = true)
    public ReportExportJob getEntityById(String id) {
        return exportJobRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Export job not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<ReportExportJobResponse> getByUser(String employeeId) {
        return exportJobRepository.findByRequestedByIdOrderByCreatedAtDesc(employeeId).stream()
                .map(ReportExportJobResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ReportExportJobResponse getById(String id) {
        ReportExportJob job = exportJobRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Export job not found: " + id));
        return ReportExportJobResponse.fromEntity(job);
    }

    @Transactional(readOnly = true)
    public List<ReportExportJobResponse> getAll() {
        return exportJobRepository.findAll().stream()
                .map(ReportExportJobResponse::fromEntity)
                .collect(Collectors.toList());
    }
}
