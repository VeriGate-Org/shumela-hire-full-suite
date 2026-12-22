package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.employee.ApplicantToEmployeeRequest;
import com.arthmatic.shumelahire.dto.onboarding.NewStarterResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.entity.onboarding.OnboardingChecklist;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.OnboardingChecklistDataRepository;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Takes a candidate from an accepted offer to an employee record with an onboarding checklist.
 *
 * <p>Separate from {@code EmployeeController} so that somebody who organises onboarding needs no
 * access to employee records: this only ever reaches people who came in through an application.
 */
@Service
public class NewStarterService {

    /** The candidate has said yes, by the application's own account. */
    private static final List<ApplicationStatus> ACCEPTED =
            List.of(ApplicationStatus.OFFER_ACCEPTED, ApplicationStatus.HIRED);

    /** Accepting or signing an offer does not move the application on, so the offer is asked too. */
    private static final List<OfferStatus> ACCEPTED_OFFERS = List.of(OfferStatus.ACCEPTED, OfferStatus.SIGNED);

    /** Ended without a hire, whatever an earlier offer says. */
    private static final Set<ApplicationStatus> ENDED = EnumSet.of(
            ApplicationStatus.OFFER_DECLINED, ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN);

    private final ApplicationDataRepository applicationRepository;
    private final ApplicantDataRepository applicantRepository;
    private final EmployeeDataRepository employeeRepository;
    private final OfferDataRepository offerRepository;
    private final OnboardingChecklistDataRepository checklistRepository;
    private final ApplicantToEmployeeService applicantToEmployeeService;

    public NewStarterService(ApplicationDataRepository applicationRepository,
                             ApplicantDataRepository applicantRepository,
                             EmployeeDataRepository employeeRepository,
                             OfferDataRepository offerRepository,
                             OnboardingChecklistDataRepository checklistRepository,
                             ApplicantToEmployeeService applicantToEmployeeService) {
        this.applicationRepository = applicationRepository;
        this.applicantRepository = applicantRepository;
        this.employeeRepository = employeeRepository;
        this.offerRepository = offerRepository;
        this.checklistRepository = checklistRepository;
        this.applicantToEmployeeService = applicantToEmployeeService;
    }

    /** Everybody who accepted an offer, soonest start first; no start date last. */
    public List<NewStarterResponse> list() {
        Map<String, Offer> offers = new HashMap<>();
        for (Offer offer : offerRepository.findByStatusIn(ACCEPTED_OFFERS)) {
            if (offer.getApplication() != null && offer.getApplication().getId() != null) {
                offers.putIfAbsent(offer.getApplication().getId(), offer);
            }
        }
        Map<String, Application> accepted = new LinkedHashMap<>();
        applicationRepository.findByStatusInOrderBySubmittedAtDesc(ACCEPTED)
                .forEach(application -> accepted.put(application.getId(), application));
        List<String> known = offers.keySet().stream().filter(id -> !accepted.containsKey(id)).toList();
        if (!known.isEmpty()) {
            applicationRepository.findAllByIds(known).stream()
                    .filter(application -> !ENDED.contains(application.getStatus()))
                    .forEach(application -> accepted.put(application.getId(), application));
        }
        if (accepted.isEmpty()) {
            return List.of();
        }
        // Both lookups are table scans on DynamoDB, so read each once rather than once per person.
        Map<String, Employee> employees = new HashMap<>();
        for (Employee employee : employeeRepository.findAll()) {
            if (employee.getApplicant() != null && employee.getApplicant().getId() != null) {
                employees.putIfAbsent(employee.getApplicant().getId(), employee);
            }
        }
        Map<String, String> checklists = new HashMap<>();
        for (OnboardingChecklist checklist : checklistRepository.findAll()) {
            if (checklist.getEmployeeId() != null) {
                checklists.putIfAbsent(checklist.getEmployeeId(), checklist.getId());
            }
        }
        return accepted.values().stream()
                .map(application -> {
                    Employee employee = employees.get(applicantId(application));
                    return describe(application, offers.get(application.getId()), employee,
                            employee == null ? null : checklists.get(employee.getId()));
                })
                .sorted(Comparator.comparing(NewStarterResponse::startDate,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Create the employee record for a candidate who accepted.
     *
     * @throws IllegalArgumentException if the application does not exist, has not reached an
     *                                  accepted offer, or already has an employee record
     */
    public NewStarterResponse createEmployee(String applicationId, ApplicantToEmployeeRequest request) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + applicationId));
        Offer offer = acceptedOffer(applicationId);
        if (!hasAccepted(application, offer)) {
            throw new IllegalArgumentException(
                    "This candidate has not accepted an offer, so they cannot be made an employee yet.");
        }
        // Who it is comes from the application, never from the request body.
        request.setApplicantId(applicantId(application));
        applicantToEmployeeService.convertApplicantToEmployee(request);
        Employee employee = employeeRepository.findByApplicantId(applicantId(application)).orElse(null);
        return describe(application, offer, employee, null);
    }

    /** Whether this employee came in through an accepted application, rather than already working here. */
    public boolean isNewStarter(String employeeId) {
        return employeeRepository.findById(employeeId)
                .map(Employee::getApplicant)
                .map(Applicant::getId)
                .map(applicationRepository::findByApplicantIdOrderBySubmittedAtDesc)
                .map(applications -> applications.stream()
                        .anyMatch(application -> hasAccepted(application, acceptedOffer(application.getId()))))
                .orElse(false);
    }

    private NewStarterResponse describe(Application application, Offer offer, Employee employee,
                                        String checklistId) {
        if (employee != null) {
            return new NewStarterResponse(application.getId(), employee.getFullName(), employee.getJobTitle(),
                    employee.getDepartment(), employee.getHireDate(), employee.getId(),
                    employee.getEmployeeNumber(), checklistId);
        }
        return new NewStarterResponse(application.getId(), nameOf(application), application.getJobTitle(),
                application.getDepartment(), offer == null ? null : offer.getStartDate(), null, null, null);
    }

    private String nameOf(Application application) {
        if (application.getCandidateName() != null && !application.getCandidateName().isBlank()) {
            return application.getCandidateName();
        }
        String id = applicantId(application);
        return id == null ? null : applicantRepository.findById(id).map(Applicant::getFullName).orElse(null);
    }

    private Offer acceptedOffer(String applicationId) {
        return offerRepository.findByApplicationId(applicationId).stream()
                .filter(offer -> ACCEPTED_OFFERS.contains(offer.getStatus()))
                .findFirst()
                .orElse(null);
    }

    private static boolean hasAccepted(Application application, Offer acceptedOffer) {
        return ACCEPTED.contains(application.getStatus())
                || (acceptedOffer != null && !ENDED.contains(application.getStatus()));
    }

    private static String applicantId(Application application) {
        return application.getApplicant() == null ? null : application.getApplicant().getId();
    }
}
