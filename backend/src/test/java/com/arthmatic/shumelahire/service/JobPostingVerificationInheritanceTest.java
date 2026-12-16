package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.JobPostingCreateRequest;
import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.entity.EmploymentType;
import com.arthmatic.shumelahire.entity.ExperienceLevel;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Verification requirements are configured only at the requisition now (register item #20,
 * reopened — see {@code RequisitionVerificationRequirementsTest}). A Job Posting still carries the
 * two fields, but only as an inherited copy taken at creation time; {@code JobPostingCreateRequest}
 * no longer has setters for them at all, so a raw API call cannot set them directly either.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobPostingVerificationInheritanceTest {

    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private JobViewLedger jobViewLedger;
    @Mock private JobAdSyncService jobAdSyncService;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;

    private JobPostingService service;

    @BeforeEach
    void setUp() {
        service = new JobPostingService(jobPostingRepository, auditLogService, jobViewLedger, jobAdSyncService,
                notificationService, requisitionRepository, userRepository, new HtmlSanitizerService());

        when(jobPostingRepository.save(any(JobPosting.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private JobPostingCreateRequest request(String requisitionId) {
        JobPostingCreateRequest request = new JobPostingCreateRequest();
        request.setRequisitionId(requisitionId);
        request.setTitle("Project Manager");
        request.setDepartment("Operations");
        request.setEmploymentType(EmploymentType.FULL_TIME);
        request.setExperienceLevel(ExperienceLevel.MID_LEVEL);
        request.setDescription("A role with enough description to pass validation on its own.");
        return request;
    }

    @Test
    @DisplayName("a posting created from a requisition inherits its verification requirements")
    void copiesRequirementsFromTheLinkedRequisition() {
        Requisition requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setRequiredCheckTypes("[\"CRIMINAL_CHECK\"]");
        requisition.setEnforceCheckCompletion(true);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));

        JobPostingResponse response = service.createJobPosting(request("req-1"), "user-1");

        assertEquals("[\"CRIMINAL_CHECK\"]", response.getRequiredCheckTypes());
        assertEquals(true, response.getEnforceCheckCompletion());
    }

    @Test
    @DisplayName("a standalone posting with no linked requisition gets no requirements")
    void standalonePostingHasNoRequirements() {
        JobPostingResponse response = service.createJobPosting(request(null), "user-1");

        assertNull(response.getRequiredCheckTypes());
        assertFalse(Boolean.TRUE.equals(response.getEnforceCheckCompletion()));
    }
}
