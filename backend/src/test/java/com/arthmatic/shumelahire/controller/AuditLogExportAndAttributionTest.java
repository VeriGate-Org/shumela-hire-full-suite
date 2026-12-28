package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.AuditLog;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.AuditLogService;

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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Two things the audit console got wrong, exercised through the real request path.
 *
 * <p>Register #135.
 *
 * <ul>
 *   <li><b>The export was one page.</b> Logs load fifty at a time and "Export CSV" built its file
 *       from the rows already on screen, then reported "Exported N audit log entries". The table
 *       beside it said "Showing X of Y events on this page" and the download did not inherit that,
 *       so somebody exporting for a PAIA request got a silently truncated file that read as
 *       complete.</li>
 *   <li><b>The POST let an admin attribute an entry to anyone.</b> {@code userId} came straight from
 *       the request body, so a fabricated entry naming another user was indistinguishable from a
 *       real one — append-only, but not tamper-evident.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuditLogExportAndAttributionTest {

    @Mock private AuditLogService auditLogService;
    @Mock private ActorResolver actorResolver;

    @InjectMocks private AuditLogController controller;

    private MockMvc mockMvc;

    private static AuditLog entry(int i) {
        AuditLog log = new AuditLog("user-" + i, "STATUS_UPDATED", "APPLICATION", "app-" + i,
                "Rejected candidate " + i);
        log.setTimestamp(LocalDateTime.now().minusMinutes(i));
        log.setUserName("User " + i);
        log.setUserRole("RECRUITER");
        return log;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(actorResolver.userId(any())).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("The export returns every row, not the first page of them")
    void exportIsNotPageScoped() throws Exception {
        List<AuditLog> all = IntStream.rangeClosed(1, 137).mapToObj(AuditLogExportAndAttributionTest::entry).toList();
        when(auditLogService.searchLogs(any(), any(Pageable.class)))
                .thenAnswer(i -> new PageImpl<>(all));

        String csv = mockMvc.perform(get("/api/audit/export"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        // 137 rows plus one header. The old client-side export would have produced 51 lines here.
        long lines = csv.lines().count();
        assertEquals(138, lines, "the export must not stop at a page boundary");
        assertTrue(csv.contains("app-137"), "the last row is missing, so the file is truncated");
    }

    @Test
    @DisplayName("The export asks for the whole set, not a fifty-row window")
    void exportRequestsEverything() throws Exception {
        when(auditLogService.searchLogs(any(), any(Pageable.class)))
                .thenAnswer(i -> new PageImpl<>(List.of(entry(1))));

        mockMvc.perform(get("/api/audit/export").param("search", "REJECTED"))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(auditLogService).searchLogs(org.mockito.ArgumentMatchers.eq("REJECTED"), pageable.capture());
        assertTrue(pageable.getValue().getPageSize() > 10_000,
                "a page size of " + pageable.getValue().getPageSize() + " would truncate the export");
    }

    @Test
    @DisplayName("The export quotes fields, so a comma in a reason cannot shift the columns")
    void detailsWithCommasStayInTheirColumn() throws Exception {
        AuditLog awkward = entry(1);
        awkward.setDetails("Rejected — not suitable, and withdrew anyway");
        when(auditLogService.searchLogs(any(), any(Pageable.class)))
                .thenAnswer(i -> new PageImpl<>(List.of(awkward)));

        // Read as UTF-8 explicitly: MockMvc's default is ISO-8859-1, which mangles the em-dash and
        // would make this look like a quoting fault rather than an encoding one.
        String csv = mockMvc.perform(get("/api/audit/export"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(csv.contains("\"Rejected — not suitable, and withdrew anyway\""), csv);
    }

    @Test
    @DisplayName("A manually created entry is attributed to the caller, not to whoever the body names")
    void thePostCannotForgeAnActor() throws Exception {
        when(actorResolver.userId(any())).thenReturn(Optional.of("real-admin"));
        when(auditLogService.saveLog(anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(i -> entry(1));

        mockMvc.perform(post("/api/audit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"someone-else\",\"action\":\"role_switch\","
                                + "\"entityType\":\"USER\",\"entityId\":\"u-1\",\"details\":\"switched\"}"))
                .andExpect(status().isCreated());

        // The body named someone-else. The trail records who actually called.
        verify(auditLogService).saveLog(org.mockito.ArgumentMatchers.eq("real-admin"),
                anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A client-supplied role is ignored — the role comes from the token")
    void thePostCannotForgeARole() throws Exception {
        when(actorResolver.userId(any())).thenReturn(Optional.of("real-admin"));
        when(auditLogService.saveLog(anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(i -> entry(1));

        mockMvc.perform(post("/api/audit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"someone-else\",\"userRole\":\"ADMIN\",\"action\":\"role_switch\","
                                + "\"entityType\":\"USER\",\"entityId\":\"u-1\",\"details\":\"switched\"}"))
                .andExpect(status().isCreated());

        // The six-argument overload is the only one that takes a role from a caller; this path must
        // not reach it, or the forgery problem simply moves one field along.
        verify(auditLogService, org.mockito.Mockito.never()).saveLog(
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    /**
     * Register #136, on IDC's decision: the full-trail export is ADMIN only.
     *
     * <p>Read from the source rather than exercised, because {@code standaloneSetup} does not apply
     * method security — the same technique {@code InterviewAuthorisationTest} uses. Narrowing by
     * annotation works where widening would not: the URL rule for {@code /api/audit/**} already
     * requires ADMIN or HR_MANAGER, and a method rule can only cut further.
     */
    @Test
    @DisplayName("The export is ADMIN only, while listing still admits HR_MANAGER")
    void exportIsAdminOnly() throws Exception {
        assertEquals("hasRole('ADMIN')", ruleFor("exportAuditLogs"),
                "taking the whole trail away is a different act from paging through it");
        assertTrue(ruleFor("getAllAuditLogs").contains("HR_MANAGER"),
                "the narrowing must not have leaked sideways onto the list");
    }

    /**
     * The @PreAuthorize expression immediately above a method.
     *
     * <p>Read from source because {@code standaloneSetup} does not apply method security — the same
     * technique {@code InterviewAuthorisationTest} uses. Only the annotation line itself is
     * inspected: an earlier version scanned the whole block above the method and matched the word
     * HR_MANAGER inside the comment explaining why HR_MANAGER was removed.
     */
    private static String ruleFor(String methodName) throws Exception {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/arthmatic/shumelahire/controller/AuditLogController.java"));
        int method = source.indexOf(" " + methodName + "(");
        assertTrue(method > 0, methodName + " not found");
        int annotation = source.lastIndexOf("@PreAuthorize(\"", method);
        assertTrue(annotation > 0, "no @PreAuthorize above " + methodName);
        int open = annotation + "@PreAuthorize(\"".length();
        return source.substring(open, source.indexOf('"', open));
    }
}
