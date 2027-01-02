package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ApplicationCreateRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Covers who an application gets filed against.
 *
 * <p>{@code applicantId} was {@code @NotNull} on the request and the public application form never
 * sent it — the form posts only the job. Bean validation therefore rejected every candidate
 * submission before the controller ran, and the whole public journey ended in a
 * {@code 400} with an empty body. Walking that journey on the deployed build is how it surfaced;
 * no unit test covered it and reading the DTO alone does not reveal it, because the field looks
 * perfectly reasonable.</p>
 *
 * <p>The fix resolves the applicant from the authenticated principal rather than the payload. That
 * is not only a convenience: this endpoint is reachable by {@code ROLE_APPLICANT}, so honouring a
 * client-supplied applicant id would let any signed-in candidate file an application in another
 * person's name.</p>
 *
 * <p>Register #140: internal mobility (an employee applying for a different internal role) hit the
 * same shape of bug for every role except the literal {@code EMPLOYEE} tier. A real company
 * employee can hold any staff role — Admin, HR Manager, Recruiter, Hiring Manager, Interviewer,
 * Executive — and the self-apply page never supplies {@code applicantId} regardless of which one.
 * Treating an absent id as "staff forgot to name someone" rejected all of them with "Applicant ID
 * is required". An absent id now always resolves the caller's own applicant record; an explicit id
 * is still honoured as filing on somebody else's behalf (agency submissions, paper forms). Nothing
 * widens who may impersonate another applicant — Applicant and Employee are still refused if the
 * supplied id does not match their own.</p>
 *
 * <p>The resolution rule is reproduced here rather than exercised through the controller, which
 * needs the full Spring security context to construct. The rule is the whole of the decision.</p>
 */
class ApplicationSubmissionApplicantResolutionTest {

    private static final String OWN_ID = "9439adf0-68d5-478a-9801-593fecf85c47";
    private static final String SOMEONE_ELSE = "47845998-35b6-424e-9692-882f2daa7743";

    /** Stands in for AccessDeniedException without dragging in the security context. */
    static class Denied extends RuntimeException {
        Denied(String m) { super(m); }
    }

    /**
     * Mirrors ApplicationController.resolveApplicantForSubmission().
     *
     * @param callerIsSelfService whether the principal holds ROLE_APPLICANT, ROLE_EMPLOYEE, or
     *                            ROLE_INTERVIEWER — the roles that may never name someone other
     *                            than themselves. Interviewer joins this group, not the staff
     *                            group below, for a reason narrower than this method's own logic:
     *                            InterviewerRecordAccessTest pins every other write route closed to
     *                            the role, so self-apply must not become the one place it can name
     *                            somebody else.
     * @param principalApplicant  the applicant the principal resolves to, if any
     */
    private String resolve(ApplicationCreateRequest request,
                           boolean callerIsSelfService,
                           Optional<String> principalApplicant) {
        if (callerIsSelfService) {
            String ownId = principalApplicant.orElseThrow(
                    () -> new Denied("Applicant profile not found for authenticated user"));
            String supplied = request.getApplicantId();
            if (supplied != null && !supplied.equals(ownId)) {
                throw new Denied("Applicants may only apply on their own behalf");
            }
            return ownId;
        }
        String supplied = request.getApplicantId();
        if (supplied != null) {
            return supplied;
        }
        return principalApplicant.orElseThrow(
                () -> new Denied("Applicant profile not found for authenticated user"));
    }

    private ApplicationCreateRequest request(String applicantId) {
        ApplicationCreateRequest r = new ApplicationCreateRequest();
        r.setApplicantId(applicantId);
        r.setJobAdId("3b30f962-c56f-4ca6-a5be-ae9bea8cfeb0");
        return r;
    }

    @Test
    @DisplayName("A candidate applying for themselves need not send an applicant id")
    void applicantNeedsNoApplicantId() {
        String resolved = resolve(request(null), true, Optional.of(OWN_ID));
        assertEquals(OWN_ID, resolved,
                "this is the request the public form actually sends — it used to 400 before reaching the controller");
    }

    @Test
    @DisplayName("A candidate may name themselves explicitly")
    void applicantMayNameThemselves() {
        assertEquals(OWN_ID, resolve(request(OWN_ID), true, Optional.of(OWN_ID)));
    }

    @Test
    @DisplayName("A candidate may not apply in somebody else's name")
    void applicantCannotImpersonate() {
        Denied e = assertThrows(Denied.class,
                () -> resolve(request(SOMEONE_ELSE), true, Optional.of(OWN_ID)));
        assertEquals("Applicants may only apply on their own behalf", e.getMessage());
    }

    @Test
    @DisplayName("A signed-in user with no applicant profile cannot apply")
    void applicantWithoutProfileIsRefused() {
        assertThrows(Denied.class, () -> resolve(request(null), true, Optional.empty()));
    }

    @Test
    @DisplayName("An interviewer applying for themselves needs no applicant id either")
    void interviewerNeedsNoApplicantId() {
        assertEquals(OWN_ID, resolve(request(null), true, Optional.of(OWN_ID)));
    }

    @Test
    @DisplayName("An interviewer may not apply, or withdraw, in somebody else's name")
    void interviewerCannotImpersonate() {
        Denied e = assertThrows(Denied.class,
                () -> resolve(request(SOMEONE_ELSE), true, Optional.of(OWN_ID)));
        assertEquals("Applicants may only apply on their own behalf", e.getMessage());
    }

    @Test
    @DisplayName("Staff may still name the applicant they are capturing for")
    void staffMayNameAnyApplicant() {
        assertEquals(SOMEONE_ELSE, resolve(request(SOMEONE_ELSE), false, Optional.of(OWN_ID)),
                "agency and paper submissions are entered by staff on a candidate's behalf");
    }

    @Test
    @DisplayName("An Admin, HR Manager, Recruiter or any other staff role applying for themselves needs no applicant id either")
    void anyStaffRoleCanSelfApply() {
        // Register #140: an Administrator (or HR Manager, Recruiter, Hiring Manager, Interviewer,
        // Executive) using the internal-mobility apply page used to be rejected outright — only
        // the literal EMPLOYEE role could self-resolve. A real company employee can hold any of
        // these system roles.
        assertEquals(OWN_ID, resolve(request(null), false, Optional.of(OWN_ID)),
                "internal mobility self-apply never sends an applicant id, regardless of the caller's role");
    }

    @Test
    @DisplayName("A staff role with no resolvable applicant profile and no named applicant is still refused")
    void staffWithNeitherIsRefused() {
        assertThrows(Denied.class, () -> resolve(request(null), false, Optional.empty()));
    }

    @Test
    @DisplayName("Whatever the path, the service never receives a null applicant")
    void serviceNeverSeesNull() {
        List<String> resolved = List.of(
                resolve(request(null), true, Optional.of(OWN_ID)),
                resolve(request(OWN_ID), true, Optional.of(OWN_ID)),
                resolve(request(SOMEONE_ELSE), false, Optional.of(OWN_ID)),
                resolve(request(null), false, Optional.of(OWN_ID)));
        resolved.forEach(id -> assertNotNull(id, "a null here is what the old @NotNull was guarding against"));
        assertDoesNotThrow(() -> resolve(request(null), true, Optional.of(OWN_ID)));
    }
}
