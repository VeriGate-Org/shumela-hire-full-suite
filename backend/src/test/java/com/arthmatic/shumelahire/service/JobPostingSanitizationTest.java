package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.JobPostingCreateRequest;
import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.entity.EmploymentType;
import com.arthmatic.shumelahire.entity.ExperienceLevel;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * JobPosting's five content fields are rich-text HTML now; this is the server-side defense
 * against a direct API call bypassing the Tiptap editor's own client-side sanitization pass.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobPostingSanitizationTest {

    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private JobViewLedger jobViewLedger;
    @Mock private JobAdSyncService jobAdSyncService;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private ObjectProvider<BackgroundCheckService> backgroundCheckProvider;

    private JobPostingService service;

    @BeforeEach
    void setUp() {
        service = new JobPostingService(jobPostingRepository, auditLogService, jobViewLedger, jobAdSyncService,
                notificationService, requisitionRepository, userRepository, backgroundCheckProvider,
                new HtmlSanitizerService());

        when(jobPostingRepository.save(any(JobPosting.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createStripsScriptTagsFromEveryContentField() {
        JobPostingCreateRequest request = new JobPostingCreateRequest();
        request.setTitle("Dealmaker");
        request.setDepartment("Corporate Finance");
        request.setEmploymentType(EmploymentType.FULL_TIME);
        request.setExperienceLevel(ExperienceLevel.MID_LEVEL);
        request.setDescription("<p>Role</p><script>alert(1)</script>");
        request.setRequirements("<ul><li>Req</li></ul><script>alert(2)</script>");
        request.setResponsibilities("<p>Resp</p><img src=x onerror=alert(3)>");
        request.setQualifications("<p>Qual</p><script>alert(4)</script>");
        request.setBenefits("<p>Benefit</p><script>alert(5)</script>");

        JobPostingResponse response = service.createJobPosting(request, "user-1");

        assertEquals("<p>Role</p>", response.getDescription());
        assertEquals("<ul><li>Req</li></ul>", response.getRequirements());
        assertEquals("<p>Resp</p>", response.getResponsibilities());
        assertEquals("<p>Qual</p>", response.getQualifications());
        assertEquals("<p>Benefit</p>", response.getBenefits());
    }
}
