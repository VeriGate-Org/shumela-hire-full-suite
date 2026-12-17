package com.arthmatic.shumelahire.service.common;

import com.arthmatic.shumelahire.service.leave.PublicHolidayService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * South African working-day counting — weekends and public holidays excluded.
 *
 * <p>Extracted out of {@code LeaveRequestService.calculateWorkingDays} (register #40) so the
 * time-to-hire KPI can use the exact same business-day semantics leave already does, rather than
 * a second copy of the same loop that could quietly drift from it.</p>
 */
@Component
public class WorkingDayCalculator {

    @Autowired
    private PublicHolidayService publicHolidayService;

    /** Working days from {@code startDate} to {@code endDate}, inclusive of both ends. */
    public int workingDaysBetween(LocalDate startDate, LocalDate endDate) {
        int workingDays = 0;
        LocalDate current = startDate;
        while (!current.isAfter(endDate)) {
            if (current.getDayOfWeek() != DayOfWeek.SATURDAY
                    && current.getDayOfWeek() != DayOfWeek.SUNDAY
                    && !publicHolidayService.isPublicHoliday(current)) {
                workingDays++;
            }
            current = current.plusDays(1);
        }
        return workingDays;
    }
}
