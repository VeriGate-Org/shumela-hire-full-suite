package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.jobboard.JobBoardConnectorRegistry;
import com.arthmatic.shumelahire.service.jobboard.ManualJobBoardConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #42: "selecting external posting once should fan out to every approved board without
 * re-selection each time." {@code JobBoardConnectorRegistry.getAvailableBoards()} already batch
 * posts; the actual gap was "approved" having no meaning anywhere — everything connected was
 * treated as approved. These pin the tenant-level default-approved-set config.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobBoardDefaultApprovedTest {

    @Mock
    private JobBoardConnectorRegistry connectorRegistry;

    @Mock
    private ManualJobBoardConnector manualConnector;

    @Mock
    private TenantDataRepository tenantRepository;

    private JobBoardService service;

    @BeforeEach
    void setUp() {
        service = new JobBoardService();
        ReflectionTestUtils.setField(service, "connectorRegistry", connectorRegistry);
        ReflectionTestUtils.setField(service, "manualConnector", manualConnector);
        ReflectionTestUtils.setField(service, "tenantRepository", tenantRepository);
        TenantContext.setCurrentTenant("idc");
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private Tenant tenant(String settingsJson) {
        Tenant tenant = new Tenant();
        tenant.setId("idc");
        tenant.setSettings(settingsJson);
        return tenant;
    }

    private Map<String, Object> board(String type) {
        Map<String, Object> board = new LinkedHashMap<>();
        board.put("type", type);
        board.put("displayName", type);
        return board;
    }

    @Test
    @DisplayName("setting and reading back the default-approved set round-trips")
    void setAndGetRoundTrips() {
        when(tenantRepository.findById("idc")).thenReturn(Optional.of(tenant("{}")));

        service.setDefaultApprovedBoardTypes(List.of(JobBoardType.LINKEDIN, JobBoardType.PNET));

        // Re-fetch simulates the save having actually persisted the new JSON.
        Tenant saved = captureSavedTenant();
        when(tenantRepository.findById("idc")).thenReturn(Optional.of(tenant(saved.getSettings())));

        Set<String> approved = service.getDefaultApprovedBoardTypes();
        assertEquals(Set.of("LINKEDIN", "PNET"), approved);
    }

    private Tenant captureSavedTenant() {
        var captor = org.mockito.ArgumentCaptor.forClass(Tenant.class);
        org.mockito.Mockito.verify(tenantRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("setting the default-approved set merges into existing settings rather than overwriting them")
    void setMergesWithExistingSettings() {
        when(tenantRepository.findById("idc"))
                .thenReturn(Optional.of(tenant("{\"branding\":{\"logoKey\":\"logos/idc.png\"}}")));

        service.setDefaultApprovedBoardTypes(List.of(JobBoardType.LINKEDIN));

        Tenant saved = captureSavedTenant();
        assertTrue(saved.getSettings().contains("logoKey"), "branding settings must survive: " + saved.getSettings());
        assertTrue(saved.getSettings().contains("LINKEDIN"));
    }

    @Test
    @DisplayName("a tenant with no jobBoards key configured reports nothing pre-approved, not an error")
    void noConfigReportsEmptySet() {
        when(tenantRepository.findById("idc")).thenReturn(Optional.of(tenant("{}")));

        assertEquals(Set.of(), service.getDefaultApprovedBoardTypes());
    }

    @Test
    @DisplayName("getAvailableBoards annotates each board with isDefaultApproved against the tenant's configured set")
    void getAvailableBoardsAnnotatesApprovedFlag() {
        when(tenantRepository.findById("idc"))
                .thenReturn(Optional.of(tenant("{\"jobBoards\":{\"defaultApprovedBoards\":[\"LINKEDIN\",\"PNET\"]}}")));
        when(connectorRegistry.getAvailableBoards())
                .thenReturn(List.of(board("LINKEDIN"), board("PNET"), board("INDEED")));

        List<Map<String, Object>> boards = service.getAvailableBoards();

        assertEquals(Boolean.TRUE, boards.stream().filter(b -> "LINKEDIN".equals(b.get("type"))).findFirst().get().get("isDefaultApproved"));
        assertEquals(Boolean.TRUE, boards.stream().filter(b -> "PNET".equals(b.get("type"))).findFirst().get().get("isDefaultApproved"));
        assertEquals(Boolean.FALSE, boards.stream().filter(b -> "INDEED".equals(b.get("type"))).findFirst().get().get("isDefaultApproved"));
    }

    @Test
    @DisplayName("getAvailableBoards flags nothing as approved for a tenant that never configured a default set — no narrower regression")
    void getAvailableBoardsWithNoConfigFlagsNothing() {
        when(tenantRepository.findById("idc")).thenReturn(Optional.of(tenant("{}")));
        when(connectorRegistry.getAvailableBoards()).thenReturn(List.of(board("LINKEDIN"), board("PNET")));

        List<Map<String, Object>> boards = service.getAvailableBoards();

        assertTrue(boards.stream().noneMatch(b -> Boolean.TRUE.equals(b.get("isDefaultApproved"))));
    }
}
