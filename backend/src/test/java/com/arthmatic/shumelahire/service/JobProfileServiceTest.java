package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.JobProfile;
import com.arthmatic.shumelahire.entity.JobProfileStatus;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.repository.JobProfileDataRepository;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The HCBP-owned job-profile library: create writes version 1, edit appends rather than
 * mutates, "current" resolves by the pointer rather than the max version number, and the
 * version history is itself the audit trail — there is no separate change-log to verify.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobProfileServiceTest {

    @Mock
    private JobProfileDataRepository jobProfileRepository;

    @Mock
    private JobProfileVersionDataRepository jobProfileVersionRepository;

    @Mock
    private AuditLogService auditLogService;

    private JobProfileService service;

    @BeforeEach
    void setUp() {
        service = new JobProfileService();
        ReflectionTestUtils.setField(service, "jobProfileRepository", jobProfileRepository);
        ReflectionTestUtils.setField(service, "jobProfileVersionRepository", jobProfileVersionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());

        when(jobProfileRepository.save(any(JobProfile.class))).thenAnswer(inv -> {
            JobProfile p = inv.getArgument(0);
            if (p.getId() == null) p.setId("profile-1");
            return p;
        });
        when(jobProfileVersionRepository.save(any(JobProfileVersion.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private JobProfileVersion content(String title, String department) {
        JobProfileVersion v = new JobProfileVersion();
        v.setTitle(title);
        v.setDepartment(department);
        v.setDescription("Does the deal things.");
        return v;
    }

    @Test
    @DisplayName("create writes a JobProfile at version 1 with a matching JobProfileVersion, and audits")
    void createWritesVersionOne() {
        JobProfile saved = service.create(content("Dealmaker", "Corporate Finance"), "user-1", "Thandi");

        assertEquals(1, saved.getCurrentVersionNumber());
        assertEquals(JobProfileStatus.ACTIVE, saved.getStatus());
        assertEquals("user-1", saved.getOwnerUserId());
        assertEquals("Dealmaker", saved.getTitle());

        verify(jobProfileVersionRepository).save(argThat(v ->
                v.getVersionNumber() == 1 && "profile-1".equals(v.getJobProfileId())
                        && "user-1".equals(v.getChangedByUserId())));
        verify(auditLogService).saveLog(eq("user-1"), eq("JOB_PROFILE_CREATED"), anyString(), eq("profile-1"), anyString());
    }

    @Test
    @DisplayName("create sanitizes script tags out of every content field before saving")
    void createSanitizesContent() {
        JobProfileVersion content = content("Dealmaker", "Corporate Finance");
        content.setDescription("<p>Role</p><script>alert(1)</script>");
        content.setRequirements("<ul><li>Req</li></ul><script>alert(2)</script>");

        service.create(content, "user-1", "Thandi");

        verify(jobProfileVersionRepository).save(argThat(v ->
                "<p>Role</p>".equals(v.getDescription()) && "<ul><li>Req</li></ul>".equals(v.getRequirements())));
    }

    @Test
    @DisplayName("create does not sanitize the new scalar header fields — they're plain values, not rich-text HTML")
    void createDoesNotSanitizeNewScalarFields() {
        JobProfileVersion content = content("Dealmaker", "Corporate Finance");
        content.setReportingTo("<script>alert(1)</script>Senior HCBP");
        content.setDivision("Human Capital (HC)");
        content.setJobGrade("P Band");

        service.create(content, "user-1", "Thandi");

        verify(jobProfileVersionRepository).save(argThat(v ->
                "<script>alert(1)</script>Senior HCBP".equals(v.getReportingTo())
                        && "Human Capital (HC)".equals(v.getDivision())
                        && "P Band".equals(v.getJobGrade())));
    }

    @Test
    @DisplayName("create denormalizes jobGrade onto the JobProfile pointer row, same as title/department")
    void createDenormalizesJobGrade() {
        JobProfileVersion content = content("Dealmaker", "Corporate Finance");
        content.setJobGrade("P Band");

        JobProfile saved = service.create(content, "user-1", "Thandi");

        assertEquals("P Band", saved.getJobGrade());
    }

    @Test
    @DisplayName("edit on a v2 profile appends v3 without mutating v2 — append-only")
    void editAppendsRatherThanOverwrites() {
        JobProfile profile = new JobProfile();
        profile.setId("profile-1");
        profile.setCurrentVersionNumber(2);
        when(jobProfileRepository.findById("profile-1")).thenReturn(Optional.of(profile));

        JobProfileVersion v2 = content("Dealmaker", "Corporate Finance");
        v2.setVersionNumber(2);
        when(jobProfileVersionRepository.findVersionHistory("profile-1")).thenReturn(List.of(v2));

        JobProfile saved = service.edit("profile-1", content("Senior Dealmaker", "Corporate Finance"),
                "Promoted the role", "user-2", "Sipho");

        assertEquals(3, saved.getCurrentVersionNumber());
        assertEquals("Senior Dealmaker", saved.getTitle());
        assertEquals(2, v2.getVersionNumber(), "the old version row must never be mutated");

        verify(jobProfileVersionRepository).save(argThat(v ->
                v.getVersionNumber() == 3 && "Promoted the role".equals(v.getChangeReason())));
        verify(auditLogService).saveLog(eq("user-2"), eq("JOB_PROFILE_VERSION_CREATED"), anyString(), eq("profile-1"), anyString());
    }

    @Test
    @DisplayName("edit sanitizes script tags out of every content field before saving")
    void editSanitizesContent() {
        JobProfile profile = new JobProfile();
        profile.setId("profile-1");
        profile.setCurrentVersionNumber(1);
        when(jobProfileRepository.findById("profile-1")).thenReturn(Optional.of(profile));
        when(jobProfileVersionRepository.findVersionHistory("profile-1")).thenReturn(List.of());

        JobProfileVersion newContent = content("Dealmaker", "Corporate Finance");
        newContent.setDescription("<p>Role</p><script>alert(1)</script>");

        service.edit("profile-1", newContent, null, "user-1", "Thandi");

        verify(jobProfileVersionRepository).save(argThat(v -> "<p>Role</p>".equals(v.getDescription())));
    }

    @Test
    @DisplayName("editing a non-existent profile throws")
    void editingMissingProfileThrows() {
        when(jobProfileRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(RuntimeException.class,
                () -> service.edit("ghost", content("X", "Y"), null, "user-1", "Thandi"));
        verifyNoInteractions(jobProfileVersionRepository);
    }

    @Test
    @DisplayName("getCurrent resolves by currentVersionNumber, not the highest version that exists")
    void getCurrentResolvesByPointerNotMax() {
        JobProfile profile = new JobProfile();
        profile.setId("profile-1");
        profile.setCurrentVersionNumber(2);
        when(jobProfileRepository.findById("profile-1")).thenReturn(Optional.of(profile));

        JobProfileVersion v2 = content("Dealmaker", "Corporate Finance");
        v2.setVersionNumber(2);
        when(jobProfileVersionRepository.findByJobProfileIdAndVersionNumber("profile-1", 2))
                .thenReturn(Optional.of(v2));

        Optional<JobProfileVersion> current = service.getCurrent("profile-1");

        assertTrue(current.isPresent());
        assertEquals(2, current.get().getVersionNumber());
        verify(jobProfileVersionRepository, never()).findByJobProfileIdAndVersionNumber(eq("profile-1"), eq(3));
    }

    @Test
    @DisplayName("getVersionHistory returns the full append-only trail")
    void versionHistoryIsTheAuditTrail() {
        JobProfileVersion v1 = content("Dealmaker", "Corporate Finance");
        v1.setVersionNumber(1);
        JobProfileVersion v2 = content("Dealmaker", "Corporate Finance");
        v2.setVersionNumber(2);
        when(jobProfileVersionRepository.findVersionHistory("profile-1")).thenReturn(List.of(v2, v1));

        List<JobProfileVersion> history = service.getVersionHistory("profile-1");

        assertEquals(2, history.size());
        assertEquals(2, history.get(0).getVersionNumber());
    }

    @Test
    @DisplayName("getVersion on a missing version number returns empty")
    void missingVersionReturnsEmpty() {
        when(jobProfileVersionRepository.findByJobProfileIdAndVersionNumber("profile-1", 99))
                .thenReturn(Optional.empty());

        assertTrue(service.getVersion("profile-1", 99).isEmpty());
    }

    @Test
    @DisplayName("archive and reactivate toggle status and each write their own audit entry")
    void archiveAndReactivateToggleStatus() {
        JobProfile profile = new JobProfile();
        profile.setId("profile-1");
        profile.setTitle("Dealmaker");
        profile.setStatus(JobProfileStatus.ACTIVE);
        when(jobProfileRepository.findById("profile-1")).thenReturn(Optional.of(profile));

        JobProfile archived = service.archive("profile-1", "user-1");
        assertEquals(JobProfileStatus.ARCHIVED, archived.getStatus());
        verify(auditLogService).saveLog(eq("user-1"), eq("JOB_PROFILE_ARCHIVED"), anyString(), eq("profile-1"), anyString());

        JobProfile reactivated = service.reactivate("profile-1", "user-1");
        assertEquals(JobProfileStatus.ACTIVE, reactivated.getStatus());
        verify(auditLogService).saveLog(eq("user-1"), eq("JOB_PROFILE_REACTIVATED"), anyString(), eq("profile-1"), anyString());
    }
}
