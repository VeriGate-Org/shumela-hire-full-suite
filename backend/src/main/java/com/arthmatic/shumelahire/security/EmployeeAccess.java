package com.arthmatic.shumelahire.security;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.performance.PerformanceContract;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.PerformanceContractDataRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Whether an employee record, or something belonging to it, is the caller's own or their report's.
 *
 * <p>The employee counterpart of {@link ApplicantAccess}. A role list decides who may call an
 * endpoint; it cannot decide whose record they may call it about. Identity is the email on the
 * token matched to the employee record, the same rule {@code /api/auth/me} uses.
 *
 * <p>Every method answers false for a record that does not exist, so probing ids reveals nothing.
 */
@Component("employeeAccess")
public class EmployeeAccess {

    private final EmployeeDataRepository employeeRepository;
    private final PerformanceContractDataRepository contractRepository;

    public EmployeeAccess(EmployeeDataRepository employeeRepository,
                          PerformanceContractDataRepository contractRepository) {
        this.employeeRepository = employeeRepository;
        this.contractRepository = contractRepository;
    }

    /** Whether this employee id is the caller's own. */
    public boolean isSelf(Authentication authentication, String employeeId) {
        return employeeId != null && !employeeId.isBlank()
                && selfId(authentication).filter(employeeId::equals).isPresent();
    }

    /** Whether the caller is this employee's reporting manager, going by the employee record. */
    public boolean manages(Authentication authentication, String employeeId) {
        if (employeeId == null || employeeId.isBlank()) {
            return false;
        }
        Optional<String> self = selfId(authentication);
        return self.isPresent() && employeeRepository.findById(employeeId)
                .map(Employee::getReportingManager)
                .map(Employee::getId)
                .filter(self.get()::equals)
                .isPresent();
    }

    /**
     * Whether the caller may use the self-service endpoints for this employee.
     *
     * <p>HR and administrators for anyone, a line manager only for themselves. The Employee role is
     * not admitted: it exists to view and apply for internal jobs.
     */
    public boolean maySelfServe(Authentication authentication, String employeeId) {
        return hasRole(authentication, "ROLE_ADMIN") || hasRole(authentication, "ROLE_HR_MANAGER")
                || (hasRole(authentication, "ROLE_LINE_MANAGER") && isSelf(authentication, employeeId));
    }

    /** Whether this performance contract is the caller's own. */
    public boolean ownsContract(Authentication authentication, String contractId) {
        return contractEmployee(contractId)
                .filter(employeeId -> isSelf(authentication, employeeId))
                .isPresent();
    }

    /**
     * Whether this performance contract belongs to somebody who reports to the caller.
     *
     * <p>Reads the employee record, not the manager named on the contract, which is only what
     * whoever created it typed in.
     */
    public boolean managesContract(Authentication authentication, String contractId) {
        return contractEmployee(contractId)
                .filter(employeeId -> manages(authentication, employeeId))
                .isPresent();
    }

    private Optional<String> contractEmployee(String contractId) {
        return contractRepository.findByIdAndTenantId(contractId, TenantContext.requireCurrentTenant())
                .map(PerformanceContract::getEmployeeId);
    }

    private static boolean hasRole(Authentication authentication, String role) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> role.equals(authority.getAuthority()));
    }

    private Optional<String> selfId(Authentication authentication) {
        String email = ActorEmail.of(authentication);
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        return employeeRepository.findByEmail(email).map(Employee::getId);
    }
}
