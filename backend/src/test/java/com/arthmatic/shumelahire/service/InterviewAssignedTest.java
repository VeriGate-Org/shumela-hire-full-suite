package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.AssignedInterviewResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** An interviewer's own interviews, and only those. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewAssignedTest {

    private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 22, 12, 0);

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private InterviewPanelService interviewPanelService;

    private InterviewService service;

    @BeforeEach
    void setUp() {
        service = new InterviewService();
        ReflectionTestUtils.setField(service, "interviewRepository", interviewRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        ReflectionTestUtils.setField(service, "interviewFeedbackRepository", interviewFeedbackRepository);
        ReflectionTestUtils.setField(service, "interviewPanelService", interviewPanelService);
        when(interviewFeedbackRepository.findByInterviewIdAndSubmittedBy(anyString(), anyString()))
                .thenReturn(Optional.empty());
    }

    private Interview interview(String id, String leadId, String panel, InterviewStatus status, LocalDateTime at) {
        Interview i = new Interview();
        i.setId(id);
        i.setApplicationId("app-1");
        i.setInterviewerId(leadId);
        i.setAdditionalInterviewers(panel);
        i.setStatus(status);
        i.setScheduledAt(at);
        return i;
    }

    @Test
    @DisplayName("Returns the ones they lead or sit on, soonest first, and nobody else's")
    void onlyTheirOwn() {
        when(interviewRepository.findAll()).thenReturn(List.of(
                interview("later", "me", null, InterviewStatus.SCHEDULED, NOON.plusDays(2)),
                interview("panel", "other", "Sipho Dlamini, naledi khumalo", InterviewStatus.SCHEDULED, NOON),
                interview("theirs", "other", "Sipho Dlamini", InterviewStatus.SCHEDULED, NOON),
                interview("similar", "other", "Naledi Khumalo-Smith", InterviewStatus.SCHEDULED, NOON),
                interview("unassigned", null, null, InterviewStatus.SCHEDULED, NOON)));

        List<AssignedInterviewResponse> result = service.getAssignedInterviews("me", "Naledi Khumalo");

        assertThat(result).extracting(AssignedInterviewResponse::id).containsExactly("panel", "later");
        assertThat(result).extracting(AssignedInterviewResponse::lead).containsExactly(false, true);
    }

    @Test
    @DisplayName("Feedback is owed until this person gives it, whoever else already has")
    void feedbackOwedIsPersonal() {
        Interview mineDone = interview("done", "me", null, InterviewStatus.COMPLETED, NOON);
        Interview colleagueOnly = interview("owed", "me", null, InterviewStatus.COMPLETED, NOON.plusHours(1));
        colleagueOnly.setFeedbackSubmittedAt(NOON.plusHours(3));
        when(interviewRepository.findAll()).thenReturn(List.of(mineDone, colleagueOnly,
                interview("future", "me", null, InterviewStatus.SCHEDULED, NOON.plusDays(1))));
        when(interviewFeedbackRepository.findByInterviewIdAndSubmittedBy("done", "me"))
                .thenReturn(Optional.of(new InterviewFeedback()));

        assertThat(service.getAssignedInterviews("me", null))
                .extracting(AssignedInterviewResponse::feedbackOwed)
                .containsExactly(false, true, false);
    }

    @Test
    @DisplayName("Names the candidate and the job")
    void namesCandidateAndJob() {
        Applicant applicant = new Applicant();
        applicant.setId("person-1");
        applicant.setName("Thandi");
        applicant.setSurname("Molefe");
        Applicant stub = new Applicant();
        stub.setId("person-1");
        Application application = new Application();
        application.setId("app-1");
        application.setApplicant(stub);
        application.setJobTitle("Risk Analyst");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(applicantRepository.findById("person-1")).thenReturn(Optional.of(applicant));
        when(interviewRepository.findAll())
                .thenReturn(List.of(interview("i", "me", null, InterviewStatus.SCHEDULED, NOON)));

        AssignedInterviewResponse row = service.getAssignedInterviews("me", null).get(0);

        assertThat(row.candidateName()).isEqualTo("Thandi Molefe");
        assertThat(row.jobTitle()).isEqualTo("Risk Analyst");
    }
}
