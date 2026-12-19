package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.BackgroundCheck;
import com.arthmatic.shumelahire.entity.BackgroundCheckResult;
import com.arthmatic.shumelahire.entity.BackgroundCheckStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The per-check-type status the Verification card needs ("3 of 4 complete", each type its own
 * row) depends on {@code resultsJson} reaching the frontend — it previously did not:
 * {@code CheckSummary} carried every other field off {@code BackgroundCheck} except this one, so
 * a row bundling several types that was still IN_PROGRESS overall showed every type as "in
 * progress" even when the provider had already cleared some of them.
 */
class VerificationSummaryDTOTest {

    @Test
    @DisplayName("resultsJson is carried through to the per-check summary, not dropped")
    void resultsJsonReachesTheSummary() {
        BackgroundCheck check = new BackgroundCheck();
        check.setId("1");
        check.setReferenceId("DA-1");
        check.setCheckTypes("[\"ID_VERIFICATION\",\"CRIMINAL_CHECK\"]");
        check.setStatus(BackgroundCheckStatus.IN_PROGRESS);
        check.setResultsJson("{\"ID_VERIFICATION\":{\"status\":\"CLEAR\"}}");

        VerificationSummaryDTO dto = new VerificationSummaryDTO(
                "app-1", List.of("ID_VERIFICATION", "CRIMINAL_CHECK"), false, List.of(check));

        assertEquals(1, dto.getChecks().size());
        assertNotNull(dto.getChecks().get(0).getResultsJson());
        assertEquals("{\"ID_VERIFICATION\":{\"status\":\"CLEAR\"}}", dto.getChecks().get(0).getResultsJson());
    }

    @Test
    @DisplayName("A null resultsJson (no results back from the provider yet) is carried through as null, not an error")
    void nullResultsJsonIsFine() {
        BackgroundCheck check = new BackgroundCheck();
        check.setId("1");
        check.setCheckTypes("[\"ID_VERIFICATION\"]");
        check.setStatus(BackgroundCheckStatus.INITIATED);

        VerificationSummaryDTO dto = new VerificationSummaryDTO(
                "app-1", List.of("ID_VERIFICATION"), false, List.of(check));

        assertEquals(null, dto.getChecks().get(0).getResultsJson());
    }

    @Test
    @DisplayName("clearCount still only counts a type once the whole row is COMPLETED/CLEAR — unchanged behaviour")
    void clearCountBehaviourUnchanged() {
        BackgroundCheck check = new BackgroundCheck();
        check.setId("1");
        check.setCheckTypes("[\"ID_VERIFICATION\"]");
        check.setStatus(BackgroundCheckStatus.COMPLETED);
        check.setOverallResult(BackgroundCheckResult.CLEAR);

        VerificationSummaryDTO dto = new VerificationSummaryDTO(
                "app-1", List.of("ID_VERIFICATION"), false, List.of(check));

        assertEquals(1, dto.getClearCount());
        assertEquals(1, dto.getTotalRequired());
    }
}
