package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.employee.ApplicantToEmployeeRequest;
import com.arthmatic.shumelahire.dto.onboarding.NewStarterResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.OnboardingChecklistDataRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NewStarterServiceTest {

    @Mock private ApplicationDataRepository applications;
    @Mock private ApplicantDataRepository applicants;
    @Mock private EmployeeDataRepository employees;
    @Mock private OfferDataRepository offers;
    @Mock private OnboardingChecklistDataRepository checklists;
    @Mock private ApplicantToEmployeeService conversion;
    @InjectMocks private NewStarterService service;

    private Application application(String id, ApplicationStatus status) {
        Applicant applicant = new Applicant();
        applicant.setId("person-" + id);
        Application application = new Application();
        application.setId(id);
        application.setApplicant(applicant);
        application.setCandidateName("Candidate " + id);
        application.setStatus(status);
        return application;
    }

    private Offer offer(Application application, OfferStatus status, LocalDate start) {
        Offer offer = new Offer();
        offer.setApplication(application);
        offer.setStatus(status);
        offer.setStartDate(start);
        return offer;
    }

    @Test
    @DisplayName("A signed offer makes a new starter even though the application still says Offered")
    void signedOfferCounts() {
        Application hired = application("1", ApplicationStatus.HIRED);
        Application signed = application("2", ApplicationStatus.OFFERED);
        when(applications.findByStatusInOrderBySubmittedAtDesc(any())).thenReturn(List.of(hired));
        when(offers.findByStatusIn(any())).thenReturn(
                List.of(offer(signed, OfferStatus.SIGNED, LocalDate.of(2027, 2, 1))));
        when(applications.findAllByIds(List.of("2"))).thenReturn(List.of(signed));

        List<NewStarterResponse> result = service.list();

        assertEquals(List.of("2", "1"), result.stream().map(NewStarterResponse::applicationId).toList());
        assertEquals(LocalDate.of(2027, 2, 1), result.get(0).startDate());
        assertNull(result.get(0).employeeId());
    }

    @Test
    @DisplayName("Somebody who withdrew after signing is not a new starter")
    void withdrawnIsLeftOut() {
        Application withdrew = application("3", ApplicationStatus.WITHDRAWN);
        when(offers.findByStatusIn(any())).thenReturn(List.of(offer(withdrew, OfferStatus.SIGNED, null)));
        when(applications.findAllByIds(List.of("3"))).thenReturn(List.of(withdrew));

        assertTrue(service.list().isEmpty());
    }

    @Test
    @DisplayName("A candidate who has not accepted cannot be made an employee")
    void refusesBeforeAcceptance() {
        when(applications.findById("4")).thenReturn(Optional.of(application("4", ApplicationStatus.OFFERED)));

        assertThrows(IllegalArgumentException.class,
                () -> service.createEmployee("4", new ApplicantToEmployeeRequest()));
        verify(conversion, never()).convertApplicantToEmployee(any());
    }

    @Test
    @DisplayName("The person converted is the applicant on the application, whatever the request says")
    void personComesFromTheApplication() {
        when(applications.findById("5")).thenReturn(Optional.of(application("5", ApplicationStatus.HIRED)));
        ApplicantToEmployeeRequest request = new ApplicantToEmployeeRequest();
        request.setApplicantId("somebody-else");

        service.createEmployee("5", request);

        verify(conversion).convertApplicantToEmployee(argThat(r -> "person-5".equals(r.getApplicantId())));
    }

    @Test
    @DisplayName("An employee with no application is not a new starter")
    void existingEmployeeIsNotANewStarter() {
        Employee longServing = new Employee();
        when(employees.findById("e1")).thenReturn(Optional.of(longServing));
        Employee starter = new Employee();
        Application accepted = application("6", ApplicationStatus.OFFER_ACCEPTED);
        starter.setApplicant(accepted.getApplicant());
        when(employees.findById("e2")).thenReturn(Optional.of(starter));
        when(applications.findByApplicantIdOrderBySubmittedAtDesc("person-6")).thenReturn(List.of(accepted));

        assertFalse(service.isNewStarter("e1"));
        assertTrue(service.isNewStarter("e2"));
    }
}
