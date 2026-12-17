package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.dto.ApplicantCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicantResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.mockito.ArgumentMatchers;
import org.junit.jupiter.api.DisplayName;

@ExtendWith(MockitoExtension.class)
class ApplicantServiceTest {

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private FileStorageService fileStorageService;

    @Mock
    private DocumentDataRepository documentRepository;

    @Mock
    private com.arthmatic.shumelahire.security.DemographicsAccess demographicsAccess;

    @InjectMocks
    private ApplicantService applicantService;

    private Applicant testApplicant;
    private ApplicantCreateRequest testRequest;

    @BeforeEach
    void setUp() {
        // Set up test applicant
        testApplicant = new Applicant();
        testApplicant.setId("1");
        testApplicant.setName("John");
        testApplicant.setSurname("Doe");
        testApplicant.setEmail("john.doe@example.com");
        testApplicant.setPhone("+1234567890");
        testApplicant.setIdPassportNumber("ID123456");
        testApplicant.setAddress("123 Main St, San Francisco, CA");
        testApplicant.setEducation("{\"degree\": \"Computer Science\", \"university\": \"MIT\"}");
        testApplicant.setExperience("{\"years\": 5, \"companies\": [\"Google\", \"Microsoft\"]}");
        testApplicant.setSkills("[\"Java\", \"Spring Boot\", \"React\"]");
        testApplicant.setCreatedAt(LocalDateTime.now());
        testApplicant.setUpdatedAt(LocalDateTime.now());

        // Set up test request
        testRequest = new ApplicantCreateRequest();
        testRequest.setName("John");
        testRequest.setSurname("Doe");
        testRequest.setEmail("john.doe@example.com");
        testRequest.setPhone("+1234567890");
        testRequest.setIdPassportNumber("ID123456");
        testRequest.setAddress("123 Main St, San Francisco, CA");
        testRequest.setEducation("{\"degree\": \"Computer Science\", \"university\": \"MIT\"}");
        testRequest.setExperience("{\"years\": 5, \"companies\": [\"Google\", \"Microsoft\"]}");
        testRequest.setSkills("[\"Java\", \"Spring Boot\", \"React\"]");
    }

    @Test
    void createApplicant_ValidRequest_ReturnsApplicantResponse() {
        // Given
        when(applicantRepository.existsByEmail(testRequest.getEmail())).thenReturn(false);
        when(applicantRepository.save(any(Applicant.class))).thenReturn(testApplicant);

        // When
        ApplicantResponse result = applicantService.createApplicant(testRequest);

        // Then
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("John");
        assertThat(result.getSurname()).isEqualTo("Doe");
        assertThat(result.getEmail()).isEqualTo("john.doe@example.com");
        verify(applicantRepository, times(1)).existsByEmail(testRequest.getEmail());
        verify(applicantRepository, times(1)).save(any(Applicant.class));
        verify(auditLogService, times(1)).logApplicantAction("1", "CREATED", "APPLICANT", "John Doe");
    }

    @Test
    void createApplicant_EmailAlreadyExists_ThrowsIllegalArgumentException() {
        // Given
        when(applicantRepository.existsByEmail(testRequest.getEmail())).thenReturn(true);

        // When & Then
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> applicantService.createApplicant(testRequest)
        );

        assertThat(exception.getMessage()).contains("Email already exists");
        verify(applicantRepository, times(1)).existsByEmail(testRequest.getEmail());
        verify(applicantRepository, never()).save(any(Applicant.class));
    }

    @Test
    void updateApplicant_ValidRequest_ReturnsUpdatedApplicantResponse() {
        // Given
        String applicantId = "1";
        ApplicantCreateRequest updateRequest = new ApplicantCreateRequest();
        updateRequest.setName("Jane");
        updateRequest.setSurname("Smith");
        updateRequest.setEmail("jane.smith@example.com");
        updateRequest.setPhone("+0987654321");
        updateRequest.setIdPassportNumber("ID654321");
        updateRequest.setAddress("456 Oak Ave, Los Angeles, CA");
        updateRequest.setEducation("{\"degree\": \"Software Engineering\", \"university\": \"Stanford\"}");
        updateRequest.setExperience("{\"years\": 7, \"companies\": [\"Apple\", \"Netflix\"]}");
        updateRequest.setSkills("[\"Python\", \"Django\", \"Vue.js\"]");

        Applicant updatedApplicant = new Applicant();
        updatedApplicant.setId(applicantId);
        updatedApplicant.setName("Jane");
        updatedApplicant.setSurname("Smith");
        updatedApplicant.setEmail("jane.smith@example.com");

        when(applicantRepository.findById(String.valueOf(applicantId))).thenReturn(Optional.of(testApplicant));
        when(applicantRepository.existsByEmail(updateRequest.getEmail())).thenReturn(false);
        when(applicantRepository.save(any(Applicant.class))).thenReturn(updatedApplicant);

        // When
        ApplicantResponse result = applicantService.updateApplicant(applicantId, updateRequest);

        // Then
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("Jane");
        assertThat(result.getSurname()).isEqualTo("Smith");
        assertThat(result.getEmail()).isEqualTo("jane.smith@example.com");
        verify(applicantRepository, times(1)).findById(String.valueOf(applicantId));
        verify(applicantRepository, times(1)).save(any(Applicant.class));
        verify(auditLogService, times(1)).logApplicantAction(applicantId, "UPDATED", "APPLICANT", "Jane Smith");
    }

    @Test
    void updateApplicant_EmailConflict_ThrowsIllegalArgumentException() {
        // Given
        String applicantId = "1";
        ApplicantCreateRequest updateRequest = new ApplicantCreateRequest();
        updateRequest.setName("Jane");
        updateRequest.setSurname("Smith");
        updateRequest.setEmail("existing.email@example.com");

        when(applicantRepository.findById(String.valueOf(applicantId))).thenReturn(Optional.of(testApplicant));
        when(applicantRepository.existsByEmail(updateRequest.getEmail())).thenReturn(true);

        // When & Then
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> applicantService.updateApplicant(applicantId, updateRequest)
        );

        assertThat(exception.getMessage()).contains("Email already exists");
        verify(applicantRepository, times(1)).findById(String.valueOf(applicantId));
        verify(applicantRepository, times(1)).existsByEmail(updateRequest.getEmail());
        verify(applicantRepository, never()).save(any(Applicant.class));
    }

    @Test
    void getApplicant_ExistingId_ReturnsApplicantResponse() {
        // Given
        String applicantId = "1";
        when(applicantRepository.findById(String.valueOf(applicantId))).thenReturn(Optional.of(testApplicant));

        // When
        ApplicantResponse result = applicantService.getApplicant(applicantId);

        // Then
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("John");
        assertThat(result.getSurname()).isEqualTo("Doe");
        assertThat(result.getEmail()).isEqualTo("john.doe@example.com");
        verify(applicantRepository, times(1)).findById(String.valueOf(applicantId));
    }

    @Test
    void findApplicantById_NonExistingId_ThrowsRuntimeException() {
        // Given
        String nonExistingId = "999";
        when(applicantRepository.findById(String.valueOf(nonExistingId))).thenReturn(Optional.empty());

        // When & Then
        assertThrows(
                RuntimeException.class,
                () -> applicantService.getApplicant(nonExistingId)
        );

        verify(applicantRepository, times(1)).findById(String.valueOf(nonExistingId));
    }

    @Test
    void validateApplicantData_ValidData_PassesValidation() {
        // Given
        ApplicantCreateRequest validRequest = new ApplicantCreateRequest();
        validRequest.setName("John");
        validRequest.setSurname("Doe");
        validRequest.setEmail("valid.email@example.com");

        // When & Then
        // This test ensures that valid data doesn't throw validation errors
        when(applicantRepository.existsByEmail(validRequest.getEmail())).thenReturn(false);
        when(applicantRepository.save(any(Applicant.class))).thenReturn(testApplicant);

        ApplicantResponse result = applicantService.createApplicant(validRequest);
        assertThat(result).isNotNull();
    }

    @Test
    void createApplicant_MinimalValidRequest_Success() {
        // Given
        ApplicantCreateRequest minimalRequest = new ApplicantCreateRequest();
        minimalRequest.setName("Jane");
        minimalRequest.setSurname("Doe");
        minimalRequest.setEmail("jane.minimal@example.com");

        when(applicantRepository.existsByEmail(minimalRequest.getEmail())).thenReturn(false);
        when(applicantRepository.save(any(Applicant.class))).thenReturn(testApplicant);

        // When
        ApplicantResponse result = applicantService.createApplicant(minimalRequest);

        // Then
        assertThat(result).isNotNull();
        verify(applicantRepository, times(1)).existsByEmail(minimalRequest.getEmail());
        verify(applicantRepository, times(1)).save(any(Applicant.class));
        verify(auditLogService, times(1)).logApplicantAction(any(), anyString(), anyString(), anyString());
    }

    // ── The masked-ID round trip ─────────────────────

    @Test
    @DisplayName("A masked ID number never overwrites the real one")
    void maskedIdNumberIsIgnoredOnUpdate() {
        // ApplicantResponse masks this field on every read, so a form that posts back what it was
        // handed sends "*****3456". Writing that would destroy the number irrecoverably.
        when(applicantRepository.findById("1")).thenReturn(Optional.of(testApplicant));
        when(applicantRepository.save(ArgumentMatchers.any(Applicant.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        testRequest.setIdPassportNumber("*****3456");
        applicantService.updateApplicant("1", testRequest);

        assertEquals("ID123456", testApplicant.getIdPassportNumber(),
                "the stored number must survive an update carrying the mask");
    }

    @Test
    @DisplayName("A genuinely new ID number still replaces the old one")
    void realIdNumberStillUpdates() {
        // The guard must not make the field permanently unwritable — correcting a mistyped ID is a
        // legitimate act, and refusing it would trade one data problem for another.
        when(applicantRepository.findById("1")).thenReturn(Optional.of(testApplicant));
        when(applicantRepository.save(ArgumentMatchers.any(Applicant.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        testRequest.setIdPassportNumber("9001015800088");
        applicantService.updateApplicant("1", testRequest);

        assertEquals("9001015800088", testApplicant.getIdPassportNumber());
    }

    @Test
    @DisplayName("Only an asterisk marks a value as masked")
    void maskDetectionIsExact() {
        assertTrue(ApplicantService.isMaskedIdNumber("*****3456"));
        assertTrue(ApplicantService.isMaskedIdNumber("*"));
        assertFalse(ApplicantService.isMaskedIdNumber("9001015800088"),
                "a real number must never be mistaken for a mask, or it becomes unwritable");
        assertFalse(ApplicantService.isMaskedIdNumber("AB1234567"));
        assertFalse(ApplicantService.isMaskedIdNumber(null),
                "null means the caller sent nothing, which is not the same as sending a mask");
    }

    @Test
    @DisplayName("Register #54: uploading a QUALIFICATION document persists both its type and the application it was uploaded against")
    void uploadDocumentPersistsQualificationTypeAndApplicationLink() throws Exception {
        when(applicantRepository.findById("1")).thenReturn(Optional.of(testApplicant));
        when(fileStorageService.store(any())).thenReturn("https://files.example.com/degree.pdf");
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));

        MockMultipartFile file = new MockMultipartFile(
                "file", "degree.pdf", "application/pdf", "contents".getBytes());

        Document result = applicantService.uploadDocument("1", "app-7", DocumentType.QUALIFICATION, file);

        assertEquals(DocumentType.QUALIFICATION, result.getType());
        assertTrue(result.isQualification());
        assertEquals("app-7", result.getApplicationId());
    }
}
