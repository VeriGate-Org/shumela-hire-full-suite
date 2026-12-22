package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.attendance.AttendanceRecord;
import com.arthmatic.shumelahire.entity.training.Certification;
import com.arthmatic.shumelahire.entity.Employee;
import com.arthmatic.shumelahire.entity.EmployeeStatus;
import com.arthmatic.shumelahire.entity.StandardReportType;
import com.arthmatic.shumelahire.entity.training.TrainingEnrollment;
import com.arthmatic.shumelahire.entity.leave.LeaveBalance;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.AttendanceRecordDataRepository;
import com.arthmatic.shumelahire.repository.CertificationDataRepository;
import com.arthmatic.shumelahire.repository.EmployeeDataRepository;
import com.arthmatic.shumelahire.repository.LeaveBalanceDataRepository;
import com.arthmatic.shumelahire.repository.TrainingEnrollmentDataRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Generates the real CSV content behind each {@link StandardReportType} — register #64. Every
 * method queries the same repositories the rest of the product reads from, not a parallel data
 * path, so this can't drift from what a user sees on the employee/application/leave screens.
 */
@Service
public class StandardExtractService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final Set<EmployeeStatus> CURRENT_STATUSES = Set.of(EmployeeStatus.ACTIVE, EmployeeStatus.PROBATION);

    @Autowired
    private EmployeeDataRepository employeeRepository;

    @Autowired
    private LeaveBalanceDataRepository leaveBalanceRepository;

    @Autowired
    private CertificationDataRepository certificationRepository;

    @Autowired
    private AttendanceRecordDataRepository attendanceRepository;

    @Autowired
    private TrainingEnrollmentDataRepository trainingEnrollmentRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    public String generate(StandardReportType type) {
        return switch (type) {
            case EMPLOYEE_ROSTER -> employeeRoster();
            case HEADCOUNT -> headcount();
            case TURNOVER -> turnover();
            case LEAVE_BALANCES -> leaveBalances();
            case TRAINING_COMPLETION -> trainingCompletion();
            case CERTIFICATIONS -> certifications();
            case RECRUITMENT_PIPELINE -> recruitmentPipeline();
            case DIVERSITY -> diversity();
            case ATTENDANCE -> attendance();
        };
    }

    private String employeeRoster() {
        StringBuilder csv = new StringBuilder(
                "Employee Number,Full Name,Email,Job Title,Department,Division,Status,Hire Date,Location\n");
        for (Employee e : currentEmployees()) {
            csv.append(row(
                    e.getEmployeeNumber(), fullName(e), e.getEmail(), e.getJobTitle(),
                    e.getDepartment(), e.getDivision(),
                    e.getStatus() != null ? e.getStatus().name() : "",
                    formatDate(e.getHireDate()), e.getLocation()
            ));
        }
        return csv.toString();
    }

    private String headcount() {
        List<Employee> current = currentEmployees();
        Map<String, Long> byDepartment = current.stream()
                .collect(Collectors.groupingBy(
                        e -> e.getDepartment() != null ? e.getDepartment() : "(unassigned)",
                        TreeMap::new, Collectors.counting()));
        StringBuilder csv = new StringBuilder("Department,Headcount\n");
        byDepartment.forEach((dept, count) -> csv.append(row(dept, count)));
        csv.append(row("Total", current.size()));
        return csv.toString();
    }

    private String turnover() {
        List<Employee> all = employeeRepository.findAll();
        LocalDate oneYearAgo = LocalDate.now().minusYears(1);
        long startHeadcount = all.stream()
                .filter(e -> e.getHireDate() != null && !e.getHireDate().isAfter(oneYearAgo))
                .filter(e -> e.getTerminationDate() == null || e.getTerminationDate().isAfter(oneYearAgo))
                .count();
        List<Employee> terminatedLastYear = all.stream()
                .filter(e -> e.getTerminationDate() != null && !e.getTerminationDate().isBefore(oneYearAgo))
                .sorted(Comparator.comparing(Employee::getTerminationDate))
                .collect(Collectors.toList());
        double rate = startHeadcount > 0 ? (terminatedLastYear.size() * 100.0 / startHeadcount) : 0.0;

        StringBuilder csv = new StringBuilder(
                "Employee Number,Full Name,Department,Termination Date,Termination Reason\n");
        for (Employee e : terminatedLastYear) {
            csv.append(row(e.getEmployeeNumber(), fullName(e), e.getDepartment(),
                    formatDate(e.getTerminationDate()), e.getTerminationReason()));
        }
        csv.append("\n");
        csv.append(row("Headcount 12 months ago", startHeadcount));
        csv.append(row("Terminations, trailing 12 months", terminatedLastYear.size()));
        csv.append(row("Annualised turnover rate (%)", String.format("%.1f", rate)));
        return csv.toString();
    }

    private String leaveBalances() {
        StringBuilder csv = new StringBuilder(
                "Employee Number,Full Name,Leave Type,Cycle Year,Entitled Days,Taken Days,Pending Days,Available Days\n");
        for (LeaveBalance b : leaveBalanceRepository.findAll()) {
            Employee e = b.getEmployee();
            csv.append(row(
                    e != null ? e.getEmployeeNumber() : "", e != null ? fullName(e) : "",
                    b.getLeaveType() != null ? b.getLeaveType().getName() : "",
                    b.getCycleYear(), b.getEntitledDays(), b.getTakenDays(), b.getPendingDays(), b.getAvailableDays()
            ));
        }
        return csv.toString();
    }

    private String trainingCompletion() {
        StringBuilder csv = new StringBuilder(
                "Employee Number,Full Name,Course,Session Start,Status,Score,Completed At\n");
        for (TrainingEnrollment en : trainingEnrollmentRepository.findAll()) {
            Employee e = en.getEmployee();
            var session = en.getSession();
            var course = session != null ? session.getCourse() : null;
            csv.append(row(
                    e != null ? e.getEmployeeNumber() : "", e != null ? fullName(e) : "",
                    course != null ? course.getTitle() : "",
                    session != null ? formatDateTime(session.getStartDate()) : "",
                    en.getStatus() != null ? en.getStatus().name() : "",
                    en.getScore(), formatDateTime(en.getCompletedAt())
            ));
        }
        return csv.toString();
    }

    private String certifications() {
        StringBuilder csv = new StringBuilder(
                "Employee Number,Full Name,Certification,Issuing Body,Issue Date,Expiry Date,Status\n");
        for (Certification c : certificationRepository.findAll()) {
            Employee e = c.getEmployee();
            csv.append(row(
                    e != null ? e.getEmployeeNumber() : "", e != null ? fullName(e) : "",
                    c.getName(), c.getIssuingBody(),
                    formatDate(c.getIssueDate()), formatDate(c.getExpiryDate()),
                    c.getStatus() != null ? c.getStatus().name() : ""
            ));
        }
        return csv.toString();
    }

    private String recruitmentPipeline() {
        StringBuilder csv = new StringBuilder(
                "Candidate,Job Title,Department,Status,Pipeline Stage,Days In Stage,Submitted\n");
        for (Application a : applicationRepository.findAll()) {
            if (a.getStatus() == null || !a.getStatus().isActive()) {
                continue;
            }
            Long daysInStage = a.getPipelineStageEnteredAt() != null
                    ? ChronoUnit.DAYS.between(a.getPipelineStageEnteredAt(), LocalDateTime.now())
                    : null;
            csv.append(row(
                    a.getCandidateName(), a.getJobTitle(), a.getDepartment(), a.getStatus().name(),
                    a.getPipelineStage() != null ? a.getPipelineStage().name() : "",
                    daysInStage, formatDateTime(a.getSubmittedAt())
            ));
        }
        return csv.toString();
    }

    private static final Comparator<DiversityKey> DIVERSITY_KEY_ORDER = Comparator
            .comparing(DiversityKey::department).thenComparing(DiversityKey::gender)
            .thenComparing(DiversityKey::race).thenComparing(DiversityKey::disabilityStatus);

    private String diversity() {
        StringBuilder csv = new StringBuilder("Department,Gender,Race,Disability Status,Headcount\n");
        Map<DiversityKey, Long> grouped = currentEmployees().stream()
                .collect(Collectors.groupingBy(this::diversityKey, () -> new TreeMap<>(DIVERSITY_KEY_ORDER),
                        Collectors.counting()));
        grouped.forEach((key, count) -> csv.append(
                row(key.department(), key.gender(), key.race(), key.disabilityStatus(), count)));
        return csv.toString();
    }

    private String attendance() {
        StringBuilder csv = new StringBuilder(
                "Employee Number,Full Name,Clock In,Clock Out,Status,Total Hours\n");
        for (AttendanceRecord r : attendanceRepository.findAll()) {
            Employee e = r.getEmployee();
            csv.append(row(
                    e != null ? e.getEmployeeNumber() : "", e != null ? fullName(e) : "",
                    formatDateTime(r.getClockIn()), formatDateTime(r.getClockOut()),
                    r.getStatus() != null ? r.getStatus().name() : "", r.getTotalHours()
            ));
        }
        return csv.toString();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private record DiversityKey(String department, String gender, String race, String disabilityStatus) {
    }

    private DiversityKey diversityKey(Employee e) {
        return new DiversityKey(orUnspecified(e.getDepartment()), orUnspecified(e.getGender()),
                orUnspecified(e.getRace()), orUnspecified(e.getDisabilityStatus()));
    }

    private List<Employee> currentEmployees() {
        return employeeRepository.findAll().stream()
                .filter(e -> CURRENT_STATUSES.contains(e.getStatus()))
                .collect(Collectors.toList());
    }

    private String fullName(Employee e) {
        String first = e.getFirstName() != null ? e.getFirstName() : "";
        String last = e.getLastName() != null ? e.getLastName() : "";
        return (first + " " + last).trim();
    }

    private String formatDate(LocalDate d) {
        return d != null ? d.format(DATE_FMT) : "";
    }

    private String formatDateTime(LocalDateTime dt) {
        return dt != null ? dt.format(DATE_FMT) : "";
    }

    private String orUnspecified(String value) {
        return value != null && !value.isBlank() ? value : "Unspecified";
    }

    private String row(Object... values) {
        StringBuilder r = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            r.append(csvField(values[i] != null ? values[i].toString() : ""));
            r.append(i < values.length - 1 ? "," : "\n");
        }
        return r.toString();
    }

    private String csvField(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
