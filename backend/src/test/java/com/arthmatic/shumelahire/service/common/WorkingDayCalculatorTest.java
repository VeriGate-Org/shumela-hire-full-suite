package com.arthmatic.shumelahire.service.common;

import com.arthmatic.shumelahire.service.leave.PublicHolidayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #40: extracted out of {@code LeaveRequestService.calculateWorkingDays} so the
 * time-to-hire KPI reuses the exact same business-day semantics leave already has, rather than a
 * second loop that could drift from it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkingDayCalculatorTest {

    @Mock
    private PublicHolidayService publicHolidayService;

    private WorkingDayCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new WorkingDayCalculator();
        ReflectionTestUtils.setField(calculator, "publicHolidayService", publicHolidayService);
        when(publicHolidayService.isPublicHoliday(any())).thenReturn(false);
    }

    @Test
    @DisplayName("A single weekday counts as one working day")
    void singleWeekdayCountsAsOne() {
        // Monday 2026-08-03
        LocalDate monday = LocalDate.of(2026, 8, 3);
        assertEquals(1, calculator.workingDaysBetween(monday, monday));
    }

    @Test
    @DisplayName("Weekends are excluded from the count")
    void weekendsExcluded() {
        // Monday 2026-08-03 to Sunday 2026-08-09: 5 weekdays, 2 weekend days
        assertEquals(5, calculator.workingDaysBetween(
                LocalDate.of(2026, 8, 3), LocalDate.of(2026, 8, 9)));
    }

    @Test
    @DisplayName("A public holiday on a weekday is excluded")
    void publicHolidayExcluded() {
        LocalDate holiday = LocalDate.of(2026, 8, 5); // Wednesday
        when(publicHolidayService.isPublicHoliday(holiday)).thenReturn(true);

        // Monday to Friday, one weekday is a public holiday: 4 working days, not 5.
        assertEquals(4, calculator.workingDaysBetween(
                LocalDate.of(2026, 8, 3), LocalDate.of(2026, 8, 7)));
    }

    @Test
    @DisplayName("Both ends are inclusive")
    void bothEndsInclusive() {
        // Monday to Tuesday: two working days, both included.
        assertEquals(2, calculator.workingDaysBetween(
                LocalDate.of(2026, 8, 3), LocalDate.of(2026, 8, 4)));
    }
}
