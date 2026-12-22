package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.attendance.AttendanceRecord;
import com.arthmatic.shumelahire.entity.attendance.AttendanceStatus;
import com.arthmatic.shumelahire.entity.training.Certification;
import com.arthmatic.shumelahire.entity.training.CertificationStatus;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.EmployeeStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.StandardReportType;
import com.arthmatic.shumelahire.entity.training.TrainingEnrollment;
import com.arthmatic.shumelahire.entity.leave.LeaveBalance;
import com.arthmatic.shumelahire.entity.leave.LeaveType;
import com.arthmatic.shumelahire.entity.training.EnrollmentStatus;
import com.arthmatic.shumelahire.entity.training.TrainingCourse;
import com.arthmatic.shumelahire.entity.training.TrainingSession;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.AttendanceRecordDataRepository;
import com.arthmatic.shumelahire.repository.CertificationDataRepository;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.LeaveBalanceDataRepository;
import com.arthmatic.shumelahire.repository.TrainingEnrollmentDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * Register #64: pins that every Standard Extract is now generated from real repository data,
 * not the previous mock that fabricated a file regardless of what was asked for.
 */
@ExtendWith(MockitoExtension.class)
class StandardExtractServiceTest {

    @Mock private EmployeeDataRepository employeeRepository;
    @Mock private LeaveBalanceDataRepository leaveBalanceRepository;
    @Mock private CertificationDataRepository certificationRepository;
    @Mock private AttendanceRecordDataRepository attendanceRepository;
    @Mock private TrainingEnrollmentDataRepository trainingEnrollmentRepository;
    @Mock private ApplicationDataRepository applicationRepository;

    @InjectMocks
    private StandardExtractService service;

    private Employee activeEmployee() {
        Employee e = new Employee();
        e.setId("emp-1");
        e.setEmployeeNumber("E001");
        e.setFirstName("Thabo");
        e.setLastName("Nkosi");
        e.setEmail("thabo@idc.co.za");
        e.setJobTitle("Recruiter");
        e.setDepartment("Human Capital");
        e.setDivision("Corporate");
        e.setStatus(EmployeeStatus.ACTIVE);
        e.setHireDate(LocalDate.of(2024, 3, 1));
        e.setGender("Female");
        e.setRace("African");
        e.setDisabilityStatus("No");
        return e;
    }

    @Test
    void employeeRosterListsOnlyCurrentEmployeesWithRealFields() {
        Employee terminated = activeEmployee();
        terminated.setId("emp-2");
        terminated.setStatus(EmployeeStatus.TERMINATED);
        when(employeeRepository.findAll()).thenReturn(List.of(activeEmployee(), terminated));

        String csv = service.generate(StandardReportType.EMPLOYEE_ROSTER);

        assertTrue(csv.startsWith("Employee Number,Full Name,Email,Job Title,Department,Division,Status,Hire Date,Location\n"));
        assertTrue(csv.contains("Thabo Nkosi"));
        assertEquals(1, csv.split("\n").length - 1, "only the active employee should appear");
    }

    @Test
    void headcountGroupsByDepartment() {
        when(employeeRepository.findAll()).thenReturn(List.of(activeEmployee()));

        String csv = service.generate(StandardReportType.HEADCOUNT);

        assertTrue(csv.contains("\"Human Capital\",\"1\""));
        assertTrue(csv.contains("\"Total\",\"1\""));
    }

    @Test
    void turnoverCountsTerminationsInTheTrailingYearOnly() {
        Employee terminatedRecently = activeEmployee();
        terminatedRecently.setId("emp-2");
        terminatedRecently.setStatus(EmployeeStatus.TERMINATED);
        terminatedRecently.setTerminationDate(LocalDate.now().minusMonths(2));
        terminatedRecently.setTerminationReason("Resigned");

        Employee terminatedLongAgo = activeEmployee();
        terminatedLongAgo.setId("emp-3");
        terminatedLongAgo.setStatus(EmployeeStatus.TERMINATED);
        terminatedLongAgo.setTerminationDate(LocalDate.now().minusYears(3));

        when(employeeRepository.findAll()).thenReturn(List.of(activeEmployee(), terminatedRecently, terminatedLongAgo));

        String csv = service.generate(StandardReportType.TURNOVER);

        assertTrue(csv.contains("Resigned"));
        assertFalse(csv.contains("emp-3"));
        assertTrue(csv.contains("Terminations, trailing 12 months"));
    }

    @Test
    void leaveBalancesReadsRealLeaveBalanceRecords() {
        LeaveBalance balance = new LeaveBalance();
        balance.setEmployee(activeEmployee());
        LeaveType annual = new LeaveType();
        annual.setName("Annual Leave");
        balance.setLeaveType(annual);
        balance.setCycleYear(2026);
        balance.setEntitledDays(BigDecimal.valueOf(21));
        balance.setTakenDays(BigDecimal.valueOf(5));
        when(leaveBalanceRepository.findAll()).thenReturn(List.of(balance));

        String csv = service.generate(StandardReportType.LEAVE_BALANCES);

        assertTrue(csv.contains("Annual Leave"));
        assertTrue(csv.contains("\"16\"")); // available = 21 - 5
    }

    @Test
    void trainingCompletionJoinsThroughSessionAndCourse() {
        TrainingCourse course = new TrainingCourse();
        course.setTitle("POPIA Awareness");
        TrainingSession session = new TrainingSession();
        session.setCourse(course);
        session.setStartDate(LocalDateTime.of(2026, 2, 1, 9, 0));
        TrainingEnrollment enrollment = new TrainingEnrollment();
        enrollment.setEmployee(activeEmployee());
        enrollment.setSession(session);
        enrollment.setStatus(EnrollmentStatus.COMPLETED);
        when(trainingEnrollmentRepository.findAll()).thenReturn(List.of(enrollment));

        String csv = service.generate(StandardReportType.TRAINING_COMPLETION);

        assertTrue(csv.contains("POPIA Awareness"));
        assertTrue(csv.contains("COMPLETED"));
    }

    @Test
    void certificationsReadsRealCertificationRecords() {
        Certification cert = new Certification();
        cert.setEmployee(activeEmployee());
        cert.setName("SHL Assessor");
        cert.setIssuingBody("SHL");
        cert.setStatus(CertificationStatus.ACTIVE);
        when(certificationRepository.findAll()).thenReturn(List.of(cert));

        String csv = service.generate(StandardReportType.CERTIFICATIONS);

        assertTrue(csv.contains("SHL Assessor"));
        assertTrue(csv.contains("ACTIVE"));
    }

    @Test
    void recruitmentPipelineExcludesTerminalApplications() {
        Application active = new Application();
        active.setCandidateName("Jane Applicant");
        active.setJobTitle("Analyst");
        active.setStatus(ApplicationStatus.SCREENING);
        active.setPipelineStage(PipelineStage.INITIAL_SCREENING);

        Application hired = new Application();
        hired.setCandidateName("Already Hired");
        hired.setStatus(ApplicationStatus.HIRED);

        when(applicationRepository.findAll()).thenReturn(List.of(active, hired));

        String csv = service.generate(StandardReportType.RECRUITMENT_PIPELINE);

        assertTrue(csv.contains("Jane Applicant"));
        assertFalse(csv.contains("Already Hired"));
    }

    @Test
    void diversityGroupsByDepartmentGenderRaceAndDisability() {
        when(employeeRepository.findAll()).thenReturn(List.of(activeEmployee()));

        String csv = service.generate(StandardReportType.DIVERSITY);

        assertTrue(csv.contains("\"Human Capital\",\"Female\",\"African\",\"No\",\"1\""));
    }

    @Test
    void diversityReportsUnspecifiedRatherThanDroppingEmployeesWithMissingFields() {
        Employee incomplete = activeEmployee();
        incomplete.setGender(null);
        incomplete.setRace("");
        when(employeeRepository.findAll()).thenReturn(List.of(incomplete));

        String csv = service.generate(StandardReportType.DIVERSITY);

        assertTrue(csv.contains("Unspecified"));
    }

    @Test
    void attendanceReadsRealClockRecords() {
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployee(activeEmployee());
        record.setClockIn(LocalDateTime.of(2026, 1, 5, 8, 0));
        record.setClockOut(LocalDateTime.of(2026, 1, 5, 17, 0));
        record.setStatus(AttendanceStatus.PRESENT);
        record.setTotalHours(BigDecimal.valueOf(9));
        when(attendanceRepository.findAll()).thenReturn(List.of(record));

        String csv = service.generate(StandardReportType.ATTENDANCE);

        assertTrue(csv.contains("PRESENT"));
        assertTrue(csv.contains("\"9\""));
    }
}
