package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.CompetencyCategory;
import com.arthmatic.shumelahire.entity.JobProfileCompetencyRating;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionCompetency;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #45 (Half A) — the requisition-level competency list persists across an edit, and
 * {@code validateCompetencies} names behavioural gaps against the linked job profile without ever
 * flagging leadership/technical entries, which have no job-profile-side source.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionCompetencyTest {

    private static final String REQ_ID = "req-45";

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private UserDataRepository userRepository;

    @Mock
    private NotificationService notificationService;

    @Mock
    private JobProfileVersionDataRepository jobProfileVersionRepository;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "delegationMatrixService", new DelegationMatrixService());
        ReflectionTestUtils.setField(service, "jobProfileVersionRepository", jobProfileVersionRepository);

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findByRole(any())).thenReturn(List.of());
    }

    private Requisition requisition(RequisitionStatus status) {
        Requisition r = new Requisition();
        r.setId(REQ_ID);
        r.setJobTitle("Risk Manager");
        r.setDepartment("Enterprise Risk Management");
        r.setStatus(status);
        return r;
    }

    private JobProfileCompetencyRating ucf(String name) {
        JobProfileCompetencyRating rating = new JobProfileCompetencyRating();
        rating.setCompetencyName(name);
        rating.setRating(JobProfileCompetencyRating.Rating.ESSENTIAL);
        return rating;
    }

    @Test
    @DisplayName("update() carries the competency list across an edit, same bug class as #46/#49/#40")
    void updateCarriesCompetenciesAcross() {
        Requisition existing = requisition(RequisitionStatus.DRAFT);
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(existing));

        Requisition updated = requisition(RequisitionStatus.DRAFT);
        updated.setCompetencies(List.of(
                new RequisitionCompetency(CompetencyCategory.BEHAVIOURAL, "Teamwork", true)));

        Requisition result = service.update(REQ_ID, updated, "actor-1");

        assertEquals(1, result.getCompetencies().size());
        assertEquals("Teamwork", result.getCompetencies().get(0).getCompetencyName());
    }

    @Test
    @DisplayName("validateCompetencies returns empty when the requisition has no linked job profile")
    void noJobProfileLinked_returnsEmpty() {
        Requisition r = requisition(RequisitionStatus.DRAFT);

        assertTrue(service.validateCompetencies(r).isEmpty());
    }

    @Test
    @DisplayName("validateCompetencies names a behavioural competency present on the profile but missing on the requisition")
    void flagsDroppedBehaviouralCompetency() {
        Requisition r = requisition(RequisitionStatus.DRAFT);
        r.setJobProfileId("profile-1");
        r.setJobProfileVersionNumber(1);
        r.setCompetencies(List.of(
                new RequisitionCompetency(CompetencyCategory.BEHAVIOURAL, "Teamwork", true)));

        JobProfileVersion version = new JobProfileVersion();
        version.setUcfCompetencyProfile(List.of(ucf("Teamwork"), ucf("Resilience")));
        when(jobProfileVersionRepository.findByJobProfileIdAndVersionNumber("profile-1", 1))
                .thenReturn(Optional.of(version));

        List<String> missing = service.validateCompetencies(r);

        assertEquals(List.of("Resilience"), missing);
    }

    @Test
    @DisplayName("validateCompetencies is silent when nothing from the profile was dropped")
    void silentWhenNothingDropped() {
        Requisition r = requisition(RequisitionStatus.DRAFT);
        r.setJobProfileId("profile-1");
        r.setJobProfileVersionNumber(1);
        r.setCompetencies(List.of(
                new RequisitionCompetency(CompetencyCategory.BEHAVIOURAL, "Teamwork", true),
                new RequisitionCompetency(CompetencyCategory.BEHAVIOURAL, "Resilience", true)));

        JobProfileVersion version = new JobProfileVersion();
        version.setUcfCompetencyProfile(List.of(ucf("Teamwork"), ucf("Resilience")));
        when(jobProfileVersionRepository.findByJobProfileIdAndVersionNumber("profile-1", 1))
                .thenReturn(Optional.of(version));

        assertTrue(service.validateCompetencies(r).isEmpty());
    }

    @Test
    @DisplayName("LEADERSHIP/TECHNICAL entries are never checked against the profile's behavioural-only list")
    void leadershipAndTechnicalNeverFlagged() {
        Requisition r = requisition(RequisitionStatus.DRAFT);
        r.setJobProfileId("profile-1");
        r.setJobProfileVersionNumber(1);
        // Only LEADERSHIP/TECHNICAL on the requisition — no BEHAVIOURAL entries at all.
        r.setCompetencies(List.of(
                new RequisitionCompetency(CompetencyCategory.LEADERSHIP, "Strategic thinking", true),
                new RequisitionCompetency(CompetencyCategory.TECHNICAL, "Risk modelling", true)));

        JobProfileVersion version = new JobProfileVersion();
        version.setUcfCompetencyProfile(List.of(ucf("Teamwork")));
        when(jobProfileVersionRepository.findByJobProfileIdAndVersionNumber("profile-1", 1))
                .thenReturn(Optional.of(version));

        // "Teamwork" is missing (correctly flagged) but nothing about Leadership/Technical appears.
        List<String> missing = service.validateCompetencies(r);

        assertEquals(List.of("Teamwork"), missing);
    }
}
