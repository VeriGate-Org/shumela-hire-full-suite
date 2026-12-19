package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.User;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #48: an open {@code assignedRecruiterIds} list, additive metadata only — no change to
 * {@code RequisitionAccess}, which already treats {@code RECRUITER} as a blanket staff role.
 * Covers the same carry-across regression class this session has already caught twice for other
 * fields (#46, #49): {@code update()}'s explicit field-copy list silently drops anything not
 * added to it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionAssignedRecruitersTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private UserDataRepository userRepository;

    @Mock
    private AuditLogService auditLogService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.existsById("recruiter-1")).thenReturn(true);
        when(userRepository.existsById("recruiter-2")).thenReturn(true);
    }

    private Requisition draftRequisition() {
        Requisition r = new Requisition();
        r.setId("req-1");
        r.setJobTitle("Dealmaker");
        r.setStatus(RequisitionStatus.DRAFT);
        return r;
    }

    @Test
    @DisplayName("create() persists assignedRecruiterIds")
    void createPersistsAssignedRecruiterIds() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Dealmaker");
        requisition.setAssignedRecruiterIds(List.of("recruiter-1", "recruiter-2"));

        Requisition saved = service.create(requisition);

        assertEquals(List.of("recruiter-1", "recruiter-2"), saved.getAssignedRecruiterIds());
    }

    @Test
    @DisplayName("update() on a DRAFT carries assignedRecruiterIds across — same bug class #46/#49 already caught")
    void updateCarriesAssignedRecruiterIdsAcross() {
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(draftRequisition()));

        Requisition updated = draftRequisition();
        updated.setAssignedRecruiterIds(List.of("recruiter-1"));

        Requisition saved = service.update("req-1", updated, "user-1");

        assertEquals(List.of("recruiter-1"), saved.getAssignedRecruiterIds());
    }

    @Test
    @DisplayName("A duplicate id is de-duplicated, preserving first-seen order")
    void duplicateIdIsDeduplicated() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Dealmaker");
        requisition.setAssignedRecruiterIds(List.of("recruiter-1", "recruiter-2", "recruiter-1"));

        Requisition saved = service.create(requisition);

        assertEquals(List.of("recruiter-1", "recruiter-2"), saved.getAssignedRecruiterIds());
    }

    @Test
    @DisplayName("An unknown recruiter id is rejected rather than silently stored")
    void unknownRecruiterIdIsRejected() {
        when(userRepository.existsById("ghost")).thenReturn(false);
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Dealmaker");
        requisition.setAssignedRecruiterIds(List.of("ghost"));

        assertThrows(IllegalArgumentException.class, () -> service.create(requisition));
    }

    @Test
    @DisplayName("A requisition with no assigned recruiters behaves exactly as today — strictly additive")
    void noAssignedRecruitersIsUnaffected() {
        Requisition requisition = new Requisition();
        requisition.setJobTitle("Dealmaker");

        Requisition saved = service.create(requisition);

        assertNull(saved.getAssignedRecruiterIds());
    }

    @Test
    @DisplayName("getAssignedRecruiters resolves ids to users")
    void getAssignedRecruitersResolvesUsers() {
        Requisition requisition = draftRequisition();
        requisition.setAssignedRecruiterIds(List.of("recruiter-1"));
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
        User recruiter = new User();
        recruiter.setId("recruiter-1");
        recruiter.setFirstName("Thandi");
        recruiter.setLastName("Nkosi");
        when(userRepository.findById("recruiter-1")).thenReturn(Optional.of(recruiter));

        List<User> resolved = service.getAssignedRecruiters("req-1");

        assertEquals(1, resolved.size());
        assertEquals("recruiter-1", resolved.get(0).getId());
    }
}
