package com.arthmatic.shumelahire.service.kpi;

import com.arthmatic.shumelahire.dto.TimeToHireKpiSummaryResponse;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionKpiBucket;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.service.OwnWork;
import com.arthmatic.shumelahire.service.common.WorkingDayCalculator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Classifies every requisition against its time-to-hire target — register item #40.
 *
 * <p>Split out of {@code RequisitionService}, the same way {@code DelegationMatrixService} was —
 * this is a distinct piece of policy (what does "on track" mean) that deserves its own file and
 * its own tests rather than growing inside an already-large service.</p>
 */
@Service
public class TimeToHireKpiService {

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private WorkingDayCalculator workingDayCalculator;

    public TimeToHireKpiSummaryResponse summary() {
        return summary(null);
    }

    /** When {@code ownerId} is given, only that person's own requisitions (see {@link OwnWork}). */
    public TimeToHireKpiSummaryResponse summary(String ownerId) {
        List<Requisition> requisitions = allRequisitions();
        if (ownerId != null) {
            requisitions.removeIf(OwnWork.requisitionsOf(ownerId).negate());
        }
        return TimeToHireKpiSummaryResponse.from(requisitions, this::classify, this::workingDaysElapsed);
    }

    private List<Requisition> allRequisitions() {
        List<Requisition> all = new ArrayList<>();
        for (RequisitionStatus status : RequisitionStatus.values()) {
            all.addAll(requisitionRepository.findByStatusOrderByCreatedAtDesc(status));
        }
        return all;
    }

    /**
     * Which of the four named buckets this requisition falls into, or null if it fits none of
     * them — not yet approved, rejected after approval, or filled within target (see the class
     * javadoc on {@link RequisitionKpiBucket}).
     */
    public RequisitionKpiBucket classify(Requisition requisition) {
        if (requisition.getTimeToHireTargetWorkingDays() == null) {
            return RequisitionKpiBucket.NO_KPI_APPLIED;
        }
        if (requisition.getApprovedAt() == null || requisition.getStatus() == RequisitionStatus.REJECTED) {
            return null;
        }

        int target = requisition.getTimeToHireTargetWorkingDays();

        if (requisition.getFilledAt() != null) {
            int elapsed = workingDayCalculator.workingDaysBetween(
                    requisition.getApprovedAt().toLocalDate(), requisition.getFilledAt().toLocalDate());
            return elapsed > target ? RequisitionKpiBucket.CLOSED_AFTER_MISSING : null;
        }

        int elapsed = workingDayCalculator.workingDaysBetween(requisition.getApprovedAt().toLocalDate(), LocalDate.now());
        return elapsed > target ? RequisitionKpiBucket.ACTIVE_AND_MISSED : RequisitionKpiBucket.ON_TRACK;
    }

    /** Working days from approval to filling (closed) or to today (still open). Null before approval. */
    public Integer workingDaysElapsed(Requisition requisition) {
        if (requisition.getApprovedAt() == null) {
            return null;
        }
        LocalDate to = requisition.getFilledAt() != null
                ? requisition.getFilledAt().toLocalDate() : LocalDate.now();
        return workingDayCalculator.workingDaysBetween(requisition.getApprovedAt().toLocalDate(), to);
    }
}
