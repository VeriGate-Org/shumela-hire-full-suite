package com.arthmatic.shumelahire.service.jobboard;

import com.arthmatic.shumelahire.entity.JobBoardPosting;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PostingStatus;
import com.arthmatic.shumelahire.repository.JobBoardPostingDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Scaffold only — no real site/list exists yet, and the "auto-publish when marked internal"
 * trigger is deliberately out of scope for this pass. These cases pin the two things that matter
 * regardless: the app must start safely with {@code microsoft.enabled=false} (today's default,
 * meaning no {@link SharePointGateway} bean exists), and once a gateway and config are present
 * the connector drives it through the same post/remove/sync shape every other board uses —
 * verified against a plain mocked {@link SharePointGateway}, not the Graph SDK's kiota builders.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SharePointConnectorTest {

    @Mock
    private SharePointGateway gateway;

    @Mock
    private ObjectProvider<SharePointGateway> gatewayProvider;

    @Mock
    private JobBoardPostingDataRepository repository;

    @Mock
    private JobPostingDataRepository jobPostingRepository;

    @Mock
    private AuditLogService auditLogService;

    private SharePointConnector connector;

    @BeforeEach
    void setUp() {
        connector = new SharePointConnector();
        ReflectionTestUtils.setField(connector, "gatewayProvider", gatewayProvider);
        ReflectionTestUtils.setField(connector, "repository", repository);
        ReflectionTestUtils.setField(connector, "jobPostingRepository", jobPostingRepository);
        ReflectionTestUtils.setField(connector, "auditLogService", auditLogService);

        when(repository.save(any(JobBoardPosting.class))).thenAnswer(inv -> {
            JobBoardPosting posting = inv.getArgument(0);
            if (posting.getId() == null) posting.setId("posting-1");
            return posting;
        });
    }

    @Test
    @DisplayName("supports SHAREPOINT and is disabled by default (no gateway, no config — microsoft.enabled=false)")
    void disabledByDefault() {
        when(gatewayProvider.getIfAvailable()).thenReturn(null);

        assertEquals(JobBoardType.SHAREPOINT, connector.getSupportedType());
        assertFalse(connector.isEnabled());
    }

    @Test
    @DisplayName("a gateway present but no site/list configured is still disabled")
    void disabledWithGatewayButNoConfig() {
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        ReflectionTestUtils.setField(connector, "siteId", "");
        ReflectionTestUtils.setField(connector, "listId", "");

        assertFalse(connector.isEnabled());
    }

    @Test
    @DisplayName("enabled once both the gateway and the site/list config are present")
    void enabledWithGatewayAndConfig() {
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        ReflectionTestUtils.setField(connector, "siteId", "site-123");
        ReflectionTestUtils.setField(connector, "listId", "list-456");

        assertTrue(connector.isEnabled());
    }

    @Test
    @DisplayName("posting creates a SharePoint list item and records the returned item id")
    void postsAJobPosting() {
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        ReflectionTestUtils.setField(connector, "siteId", "site-123");
        ReflectionTestUtils.setField(connector, "listId", "list-456");

        JobPosting jp = new JobPosting();
        jp.setId("job-1");
        jp.setTitle("Dealmaker");
        jp.setDepartment("Corporate Finance");
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(jp));
        when(gateway.createListItem(eq("site-123"), eq("list-456"), anyMap())).thenReturn("item-789");

        JobBoardPosting result = connector.post("job-1", "{}");

        assertEquals(PostingStatus.POSTED, result.getStatus());
        assertEquals("item-789", result.getExternalPostId());
        verify(gateway).createListItem(eq("site-123"), eq("list-456"),
                argThat((Map<String, Object> fields) -> "Dealmaker".equals(fields.get("Title"))));
    }

    @Test
    @DisplayName("posting fails gracefully when the gateway is unavailable, rather than throwing out of the connector")
    void postFailsGracefullyWhenDisabled() {
        when(gatewayProvider.getIfAvailable()).thenReturn(null);

        JobPosting jp = new JobPosting();
        jp.setId("job-1");
        jp.setTitle("Dealmaker");
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(jp));

        JobBoardPosting result = connector.post("job-1", "{}");

        assertEquals(PostingStatus.FAILED, result.getStatus());
        assertNotNull(result.getErrorMessage());
    }

    @Test
    @DisplayName("removing a posting deletes the SharePoint list item")
    void removesAPosting() {
        when(gatewayProvider.getIfAvailable()).thenReturn(gateway);
        ReflectionTestUtils.setField(connector, "siteId", "site-123");
        ReflectionTestUtils.setField(connector, "listId", "list-456");

        JobBoardPosting posting = new JobBoardPosting();
        posting.setId("posting-1");
        posting.setExternalPostId("item-789");
        when(repository.findById("posting-1")).thenReturn(Optional.of(posting));

        JobBoardPosting result = connector.remove("posting-1");

        assertEquals(PostingStatus.REMOVED, result.getStatus());
        verify(gateway).deleteListItem("site-123", "list-456", "item-789");
    }

    @Test
    @DisplayName("zero changes needed to JobBoardService/JobBoardConnectorRegistry — the connector implements the plain interface")
    void implementsTheSharedConnectorInterface() {
        assertTrue(connector instanceof JobBoardConnector);
    }
}
