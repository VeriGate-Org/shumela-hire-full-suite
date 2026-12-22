package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.controller.onboarding.OnboardingController;
import com.arthmatic.shumelahire.controller.performance.PerformanceManagementController;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.entity.onboarding.OnboardingChecklist;
import com.arthmatic.shumelahire.entity.onboarding.OnboardingChecklistItem;
import com.arthmatic.shumelahire.entity.performance.PerformanceContract;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.OnboardingChecklistDataRepository;
import com.arthmatic.shumelahire.repository.OnboardingTemplateDataRepository;
import com.arthmatic.shumelahire.repository.PerformanceContractDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.security.EmployeeAccess;
import com.arthmatic.shumelahire.service.AuditLogService;
import com.arthmatic.shumelahire.service.NewStarterService;
import com.arthmatic.shumelahire.service.performance.PerformanceManagementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Onboarding checklists and performance contracts, called through Spring's real method security.
 *
 * <p>Neither checked who was asking: anybody signed in, a candidate included, could tick off a
 * stranger's onboarding, read every performance contract, or approve one in somebody else's name.
 *
 * <p>Thandi reports to Musa. Sipho is a colleague of Thandi with no claim on Thandi's records.
 */
class EmployeeRecordAccessTest {

    @Configuration
    @EnableMethodSecurity
    static class Security {
    }

    /** The self-service controller's own rule, without the ten collaborators the controller needs. */
    static class SelfService {
        @PreAuthorize("@employeeAccess.maySelfServe(authentication, #employeeId)")
        public void bankDetails(String employeeId) {
        }
    }

    private static final List<String> ROLES = List.of("ADMIN", "HR_MANAGER", "EXECUTIVE", "LINE_MANAGER",
            "HR_ADMINISTRATOR", "HIRING_MANAGER", "RECRUITER", "INTERVIEWER", "EMPLOYEE", "APPLICANT");

    private final EmployeeDataRepository employees = mock(EmployeeDataRepository.class);
    private final OnboardingChecklistDataRepository checklists = mock(OnboardingChecklistDataRepository.class);
    private final PerformanceContractDataRepository contracts = mock(PerformanceContractDataRepository.class);
    private final PerformanceManagementService performanceService = mock(PerformanceManagementService.class);
    private final OnboardingChecklistItem item = new OnboardingChecklistItem();

    private AnnotationConfigApplicationContext context;
    private OnboardingController onboarding;
    private PerformanceManagementController performance;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("t-1");
        Employee musa = employee("musa", null);
        employee("thandi", musa);
        employee("sipho", null);

        item.setId("item-1");
        item.setIsRequired(true);
        OnboardingChecklist checklist = new OnboardingChecklist();
        checklist.setId("list-1");
        checklist.setEmployeeId("thandi");
        checklist.setItems(List.of(item));
        when(checklists.findById(anyString())).thenReturn(Optional.empty());
        when(checklists.findById("list-1")).thenReturn(Optional.of(checklist));

        PerformanceContract contract = new PerformanceContract();
        contract.setEmployeeId("thandi");
        // What the contract claims about the manager must not count; the employee record does.
        contract.setManagerId("sipho");
        when(contracts.findByIdAndTenantId(anyString(), anyString())).thenReturn(Optional.empty());
        when(contracts.findByIdAndTenantId("contract-1", "t-1")).thenReturn(Optional.of(contract));

        context = new AnnotationConfigApplicationContext();
        context.register(Security.class, SelfService.class, OnboardingController.class, PerformanceManagementController.class);
        // Singletons, not bean definitions: Spring would try to autowire the fields of a mock.
        Map.of("employeeAccess", new EmployeeAccess(employees, contracts),
                "actorResolver", new ActorResolver(mock(UserDataRepository.class)),
                "checklistRepository", checklists,
                "templateRepository", mock(OnboardingTemplateDataRepository.class),
                "auditLogService", mock(AuditLogService.class),
                "newStarterService", mock(NewStarterService.class),
                "performanceManagementService", performanceService)
                .forEach(context.getBeanFactory()::registerSingleton);
        context.refresh();
        onboarding = context.getBean(OnboardingController.class);
        performance = context.getBean(PerformanceManagementController.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private Employee employee(String id, Employee manager) {
        Employee employee = new Employee();
        employee.setId(id);
        employee.setReportingManager(manager);
        when(employees.findById(id)).thenReturn(Optional.of(employee));
        when(employees.findByEmail(id + "@example.com")).thenReturn(Optional.of(employee));
        return employee;
    }

    private static Authentication as(String person, String role) {
        User user = new User();
        user.setId("user-" + person);
        user.setFirstName(person);
        user.setEmail(person + "@example.com");
        Authentication authentication = new TestingAuthenticationToken(user, null, "ROLE_" + role);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }

    private static boolean allowed(String person, String role, Consumer<Authentication> call) {
        try {
            call.accept(as(person, role));
            return true;
        } catch (AccessDeniedException e) {
            return false;
        }
    }

    /** The roles that get through for somebody with no connection to the record. */
    private static Set<String> admitted(Consumer<Authentication> call) {
        Set<String> roles = new TreeSet<>();
        for (String role : ROLES) {
            if (allowed("sipho", role, call)) {
                roles.add(role);
            }
        }
        return roles;
    }

    private void tick(Authentication who) {
        onboarding.updateChecklistItem(who, "list-1", "item-1", Map.of("status", "COMPLETED", "completedBy", "Someone else"));
    }

    @Test
    @DisplayName("A checklist is open to the onboarding roles only, not to the employee it belongs to")
    void checklists() {
        Set<String> staff = Set.of("ADMIN", "HR_MANAGER", "LINE_MANAGER", "HR_ADMINISTRATOR");
        List<Consumer<Authentication>> calls = List.of(this::tick,
                who -> onboarding.getChecklist("list-1"),
                who -> onboarding.getProgress("list-1"),
                who -> onboarding.getChecklistsByEmployee("thandi"));
        for (Consumer<Authentication> call : calls) {
            assertEquals(staff, admitted(call));
            assertFalse(allowed("thandi", "EMPLOYEE", call));
        }
    }

    @Test
    @DisplayName("A ticked item names whoever ticked it, not a name sent in the request")
    void completedByIsTheActor() {
        tick(as("musa", "LINE_MANAGER"));
        assertEquals("musa", item.getCompletedBy());
    }

    @Test
    @DisplayName("Contracts are read by HR, Executives, and line managers for themselves and their reports")
    void readingContracts() {
        Set<String> all = Set.of("ADMIN", "HR_MANAGER", "EXECUTIVE");
        assertEquals(all, admitted(who -> performance.getContracts(null)));
        List<Consumer<Authentication>> calls = List.of(
                who -> performance.getContracts("thandi"), who -> performance.getContract("contract-1"));
        for (Consumer<Authentication> call : calls) {
            assertEquals(all, admitted(call));
            assertFalse(allowed("thandi", "EMPLOYEE", call));
            assertTrue(allowed("thandi", "LINE_MANAGER", call));
            assertTrue(allowed("musa", "LINE_MANAGER", call));
            assertFalse(allowed("musa", "EMPLOYEE", call));
        }
    }

    @Test
    @DisplayName("Contracts are approved by HR or the employee's manager, and never by the employee")
    void approvingContracts() {
        Consumer<Authentication> approve = who -> performance.approveContract(
                "contract-1", new PerformanceManagementController.ApprovalRequest(), who);
        assertEquals(Set.of("ADMIN", "HR_MANAGER"), admitted(approve));
        for (String role : ROLES) {
            assertFalse(allowed("thandi", role, approve), role + " approved their own contract");
        }
        verify(performanceService, never()).approveContract(any(), eq("user-thandi"), any(), any());

        assertTrue(allowed("musa", "LINE_MANAGER", approve));
        verify(performanceService).approveContract("contract-1", "user-musa", null, "t-1");
    }

    @Test
    @DisplayName("Contracts are submitted by HR, and by line managers for themselves and their reports")
    void submittingContracts() {
        Consumer<Authentication> submit = who -> performance.submitContract("contract-1");
        assertEquals(Set.of("ADMIN", "HR_MANAGER"), admitted(submit));
        assertFalse(allowed("thandi", "EMPLOYEE", submit));
        assertTrue(allowed("thandi", "LINE_MANAGER", submit));
        assertTrue(allowed("musa", "LINE_MANAGER", submit));
    }

    @Test
    @DisplayName("Cycles and templates are set up by HR and read by those who see performance")
    void cyclesAndTemplates() {
        List<Consumer<Authentication>> writes = List.of(
                who -> performance.createCycle(new PerformanceManagementService.CreateCycleRequest(), who),
                who -> performance.activateCycle("cycle-1"),
                who -> performance.createContract(new PerformanceManagementService.CreateContractRequest()),
                who -> performance.createTemplate(new PerformanceManagementService.CreateTemplateRequest(), who));
        for (Consumer<Authentication> call : writes) {
            assertEquals(Set.of("ADMIN", "HR_MANAGER"), admitted(call));
        }
        List<Consumer<Authentication>> reads = List.of(
                who -> performance.getCycles(), who -> performance.getCycle("cycle-1"),
                who -> performance.getTemplates(), who -> performance.getTemplate("template-1"));
        for (Consumer<Authentication> call : reads) {
            assertEquals(Set.of("ADMIN", "HR_MANAGER", "EXECUTIVE", "LINE_MANAGER"), admitted(call));
        }
    }

    @Test
    @DisplayName("Bank details and the rest of self-service: HR for anyone, a line manager only for themselves")
    void selfService() throws NoSuchMethodException {
        String rule = SelfService.class.getMethod("bankDetails", String.class)
                .getAnnotation(PreAuthorize.class).value();
        assertEquals(rule, EmployeeSelfServiceController.class.getAnnotation(PreAuthorize.class).value());

        SelfService service = context.getBean(SelfService.class);
        Consumer<Authentication> call = who -> service.bankDetails("thandi");
        assertEquals(Set.of("ADMIN", "HR_MANAGER"), admitted(call));
        assertTrue(allowed("thandi", "LINE_MANAGER", call));
        assertFalse(allowed("musa", "LINE_MANAGER", call), "a manager is not their report");
        assertFalse(allowed("thandi", "EMPLOYEE", call));

        for (Method method : EmployeeSelfServiceController.class.getDeclaredMethods()) {
            if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)
                    && !method.isAnnotationPresent(PreAuthorize.class)) {
                assertTrue(Arrays.stream(method.getParameters()).anyMatch(p -> p.getName().equals("employeeId")),
                        method.getName() + " inherits a rule about an employeeId it does not take");
            }
        }
    }

    @Test
    @DisplayName("Every endpoint on both controllers has a rule")
    void everyEndpointIsGuarded() {
        for (Class<?> controller : List.of(OnboardingController.class, PerformanceManagementController.class)) {
            for (Method method : controller.getDeclaredMethods()) {
                if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                    assertTrue(method.isAnnotationPresent(PreAuthorize.class), method.getName() + " has no rule");
                }
            }
        }
    }
}
