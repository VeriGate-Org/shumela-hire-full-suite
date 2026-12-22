package com.arthmatic.shumelahire.dto.onboarding;

import java.time.LocalDate;

/**
 * Somebody who accepted an offer, with only what onboarding needs.
 *
 * <p>An HR Administrator reads this and has no access to the employee directory, so nothing here
 * may be personal beyond the name: no contact details, ID number, pay or equity fields.
 *
 * @param employeeId     null until the employee record is created
 * @param employeeNumber null until the employee record is created
 * @param startDate      from the accepted offer, or the hire date once there is an employee record
 * @param checklistId    their onboarding checklist, null until one is started
 */
public record NewStarterResponse(
        String applicationId,
        String name,
        String jobTitle,
        String department,
        LocalDate startDate,
        String employeeId,
        String employeeNumber,
        String checklistId) {
}
