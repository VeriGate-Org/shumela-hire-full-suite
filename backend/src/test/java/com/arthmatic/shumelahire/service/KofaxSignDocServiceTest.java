package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
import com.arthmatic.shumelahire.repository.EmployeeDocumentDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class KofaxSignDocServiceTest {

    @Mock
    private OfferDataRepository offerRepository;

    @Mock
    private EmployeeDocumentDataRepository employeeDocumentRepository;

    @Mock
    private ConsentRequestDataRepository consentRequestRepository;

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private ContractDocumentService contractDocumentService;

    @InjectMocks
    private KofaxSignDocService service;

    private Offer offer;

    @BeforeEach
    void setUp() throws IOException {
        when(contractDocumentService.renderOfferPackage(any(Offer.class))).thenReturn("%PDF-1.4 fake offer document".getBytes());

        ReflectionTestUtils.setField(service, "baseUrl", "https://signdoc.idc.example/signdoc");
        ReflectionTestUtils.setField(service, "username", "svc-shumelahire");
        ReflectionTestUtils.setField(service, "password", "test-password");
        ReflectionTestUtils.setField(service, "webhookAuthToken", "shared-secret");
        ReflectionTestUtils.setField(service, "restTemplate", restTemplate);

        ESignatureEventApplier applier = new ESignatureEventApplier();
        ReflectionTestUtils.setField(applier, "offerRepository", offerRepository);
        ReflectionTestUtils.setField(applier, "employeeDocumentRepository", employeeDocumentRepository);
        ReflectionTestUtils.setField(applier, "consentRequestRepository", consentRequestRepository);
        ReflectionTestUtils.setField(service, "eventApplier", applier);

        offer = new Offer();
        offer.setId("1");
        offer.setOfferNumber("OFF-2026-001");
        offer.setJobTitle("Systems Analyst");
        offer.setDepartment("Information Technology");
        offer.setCurrency("ZAR");
        offer.setBaseSalary(new BigDecimal("780000"));
        offer.setStartDate(LocalDate.of(2026, 10, 1));
        offer.setStatus(OfferStatus.SENT);

        when(offerRepository.save(any(Offer.class))).thenAnswer(inv -> inv.getArgument(0));
        when(offerRepository.findAll()).thenReturn(List.of(offer));

        Map<String, Object> authResponse = new HashMap<>();
        authResponse.put("token", "bearer-token-123");
        when(restTemplate.exchange(contains("/users/authentication"), eq(HttpMethod.POST), any(), eq(Map.class)))
            .thenReturn(new ResponseEntity<>(authResponse, HttpStatus.OK));
    }

    @Test
    void sendForSignatureCreatesAPackageAndStartsIt() {
        Map<String, Object> packageResponse = new HashMap<>();
        packageResponse.put("id", "PKG-001");
        when(restTemplate.exchange(contains("/rest/v8/package"), eq(HttpMethod.POST), any(), eq(Map.class)))
            .thenReturn(new ResponseEntity<>(packageResponse, HttpStatus.CREATED));
        when(restTemplate.exchange(contains("/scheduler"), eq(HttpMethod.POST), any(), eq(Void.class)))
            .thenReturn(new ResponseEntity<>(HttpStatus.OK));

        String packageId = service.sendForSignature(offer, "candidate@example.com", "Thandi Mokoena");

        assertEquals("PKG-001", packageId);
        assertEquals(OfferStatus.AWAITING_SIGNATURE, offer.getStatus());
        assertEquals("sent", offer.getESignatureStatus());
        assertEquals("kofax", offer.getESignatureProvider());
        assertEquals("candidate@example.com", offer.getESignatureSignerEmail());
        assertNotNull(offer.getESignatureSentAt());
        verify(offerRepository).save(offer);
        verify(restTemplate).exchange(contains("/packages/PKG-001/scheduler"), eq(HttpMethod.POST), any(), eq(Void.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendForSignatureSendsARealPdfNotTheOldHtmlStub() {
        Map<String, Object> packageResponse = new HashMap<>();
        packageResponse.put("id", "PKG-001");
        ArgumentCaptor<HttpEntity> packageRequest = ArgumentCaptor.forClass(HttpEntity.class);
        when(restTemplate.exchange(contains("/rest/v8/package"), eq(HttpMethod.POST), packageRequest.capture(), eq(Map.class)))
            .thenReturn(new ResponseEntity<>(packageResponse, HttpStatus.CREATED));
        when(restTemplate.exchange(contains("/scheduler"), eq(HttpMethod.POST), any(), eq(Void.class)))
            .thenReturn(new ResponseEntity<>(HttpStatus.OK));

        service.sendForSignature(offer, "candidate@example.com", "Thandi Mokoena");

        Map<String, Object> body = (Map<String, Object>) packageRequest.getValue().getBody();
        List<Map<String, Object>> documents = (List<Map<String, Object>>) body.get("documents");
        Map<String, Object> document = documents.get(0);

        assertEquals("application/pdf", document.get("mimeType"));
        byte[] decoded = Base64.getDecoder().decode((String) document.get("content"));
        assertTrue(new String(decoded).startsWith("%PDF"), "expected real PDF bytes, not the old HTML stub");
    }

    @Test
    void getEnvelopeStatusNormalisesSignDocPackageStates() {
        assertStatusMapsTo("STARTED", "sent");
        assertStatusMapsTo("COMPLETE", "completed");
        assertStatusMapsTo("REJECTED", "declined");
        assertStatusMapsTo("EXPIRED", "expired");
        assertStatusMapsTo("CANCELED", "voided");
    }

    private void assertStatusMapsTo(String kofaxState, String expected) {
        Map<String, Object> statusResponse = new HashMap<>();
        statusResponse.put("state", kofaxState);
        when(restTemplate.exchange(eq("https://signdoc.idc.example/signdoc/rest/v8/packages/PKG-001"),
            eq(HttpMethod.GET), any(), eq(Map.class)))
            .thenReturn(new ResponseEntity<>(statusResponse, HttpStatus.OK));

        assertEquals(expected, service.getEnvelopeStatus("PKG-001"), "state " + kofaxState);
    }

    @Test
    void webhookCompletedStateSignsTheOffer() {
        offer.setESignatureEnvelopeId("PKG-001");

        Map<String, Object> event = new HashMap<>();
        event.put("event", "package-state-change");
        event.put("packageId", "PKG-001");
        event.put("state", "COMPLETE");

        service.handleWebhookEvent(event);

        assertEquals(OfferStatus.SIGNED, offer.getStatus());
        assertEquals("completed", offer.getESignatureStatus());
        assertNotNull(offer.getESignatureCompletedAt());
    }

    @Test
    void webhookRejectedStateDeclinesTheOffer() {
        offer.setESignatureEnvelopeId("PKG-001");

        Map<String, Object> event = new HashMap<>();
        event.put("event", "package-state-change");
        event.put("packageId", "PKG-001");
        event.put("state", "REJECTED");

        service.handleWebhookEvent(event);

        assertEquals(OfferStatus.DECLINED, offer.getStatus());
        assertEquals("declined", offer.getESignatureStatus());
    }

    @Test
    void verifyWebhookSignatureRequiresTheConfiguredSharedSecret() {
        Map<String, Object> event = Map.of("packageId", "PKG-001");

        assertTrue(service.verifyWebhookSignature(Map.of("x-auth-token", "shared-secret"), event));
        assertFalse(service.verifyWebhookSignature(Map.of("x-auth-token", "wrong-secret"), event));
        assertFalse(service.verifyWebhookSignature(Map.of(), event));
    }

    @Test
    void verifyWebhookSignatureFailsClosedWhenNoSecretIsConfigured() {
        ReflectionTestUtils.setField(service, "webhookAuthToken", "");

        assertFalse(service.verifyWebhookSignature(Map.of("x-auth-token", "anything"), Map.of()));
    }

    @Test
    void voidEnvelopeDeletesThePackage() {
        when(restTemplate.exchange(contains("/packages/PKG-001"), eq(HttpMethod.DELETE), any(), eq(Void.class)))
            .thenReturn(new ResponseEntity<>(HttpStatus.NO_CONTENT));

        service.voidEnvelope("PKG-001", "Offer withdrawn");

        verify(restTemplate).exchange(contains("/packages/PKG-001"), eq(HttpMethod.DELETE), any(), eq(Void.class));
    }
}
