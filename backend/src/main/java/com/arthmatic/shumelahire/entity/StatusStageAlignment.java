package com.arthmatic.shumelahire.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * Keeps {@link ApplicationStatus} and {@link PipelineStage} from contradicting each other.
 *
 * <p>An application carries both. {@code PipelineService} and {@code ApplicationManagementService}
 * move {@code pipelineStage} and stamp {@code pipelineStageEnteredAt};
 * {@code ApplicationService.updateApplicationStatus} — the endpoint behind
 * {@code PUT /api/applications/{id}/status}, which is what the application detail page and the
 * applications list both call — moved only {@code status} and touched neither. Advancing a
 * candidate from the detail page therefore left the pipeline board showing them where they were,
 * with a stage-entry timestamp that no longer described anything.
 *
 * <p><b>The mapping is deliberately lossy in one direction and this class is built around that.</b>
 * Sixteen stages fold onto thirteen statuses, so a status cannot tell you <i>which</i> interview a
 * candidate is at — {@code INTERVIEW_COMPLETED} is true of a first interview, a panel and a final
 * one alike. Rewriting the stage on every status change would quietly demote a candidate whom a
 * recruiter had placed at {@code PANEL_INTERVIEW} back to {@code FIRST_INTERVIEW}, which is a worse
 * failure than the one being fixed.
 *
 * <p>So each status names <b>the stages consistent with it</b> and one canonical stage to use when
 * none of them applies. If the application is already at a consistent stage it is left alone; only
 * a genuine contradiction moves it, and only then is {@code pipelineStageEnteredAt} restamped —
 * because that field means "when this stage was entered", not "when this record was last touched".
 */
public final class StatusStageAlignment {

    private StatusStageAlignment() {
    }

    /** The stages that do not contradict the given status. */
    public static Set<PipelineStage> consistentStages(ApplicationStatus status) {
        return switch (status) {
            case SUBMITTED -> EnumSet.of(PipelineStage.APPLICATION_RECEIVED);
            case SCREENING -> EnumSet.of(PipelineStage.INITIAL_SCREENING, PipelineStage.PHONE_SCREENING);
            // Any interview stage satisfies both interview statuses: the status records that an
            // interview is scheduled or done, never which round it was.
            case INTERVIEW_SCHEDULED, INTERVIEW_COMPLETED -> EnumSet.of(
                    PipelineStage.FIRST_INTERVIEW,
                    PipelineStage.TECHNICAL_ASSESSMENT,
                    PipelineStage.SECOND_INTERVIEW,
                    PipelineStage.PANEL_INTERVIEW,
                    PipelineStage.MANAGER_INTERVIEW,
                    PipelineStage.FINAL_INTERVIEW);
            case REFERENCE_CHECK -> EnumSet.of(
                    PipelineStage.REFERENCE_CHECK, PipelineStage.BACKGROUND_CHECK);
            case OFFER_PENDING -> EnumSet.of(PipelineStage.OFFER_PREPARATION);
            case OFFERED -> EnumSet.of(
                    PipelineStage.OFFER_EXTENDED, PipelineStage.OFFER_NEGOTIATION);
            case OFFER_ACCEPTED -> EnumSet.of(PipelineStage.OFFER_ACCEPTED);
            // A declined offer set from the status lands on REJECTED, the canonical stage for an
            // ended, unsuccessful process. The more specific endings are left alone when a board
            // move chose them.
            case OFFER_DECLINED -> EnumSet.of(PipelineStage.REJECTED, PipelineStage.OFFER_DECLINED);
            case REJECTED -> EnumSet.of(
                    PipelineStage.REJECTED, PipelineStage.NO_SHOW, PipelineStage.DUPLICATE);
            case WITHDRAWN -> EnumSet.of(PipelineStage.WITHDRAWN);
            case HIRED -> EnumSet.of(PipelineStage.HIRED);
        };
    }

    /**
     * The stage to move to when the current one contradicts the status.
     *
     * <p>The earliest consistent stage, so a status change never advances a candidate further than
     * the status itself establishes. Marking someone {@code INTERVIEW_COMPLETED} puts them at a
     * first interview, not a final one.
     */
    public static PipelineStage canonicalStage(ApplicationStatus status) {
        return consistentStages(status).stream()
                .min((a, b) -> Integer.compare(a.getOrder(), b.getOrder()))
                .orElseThrow();
    }

    /** Rejected, withdrawn or declined: over, and not with a hire. */
    public static boolean hasEndedUnsuccessfully(ApplicationStatus status) {
        return status != null && status.isTerminal() && status != ApplicationStatus.HIRED;
    }

    /**
     * The status an application should have once its stage is {@code stage}: the other direction,
     * for moves made on the pipeline board.
     *
     * <p>A status that already agrees is kept, so {@code INTERVIEW_COMPLETED} survives a move from a
     * first interview to a panel. So is one that has ended: moving a card must not quietly reopen a
     * candidacy that was rejected or withdrawn.
     */
    public static ApplicationStatus statusAfterMove(ApplicationStatus current, PipelineStage stage) {
        if (current != null && (current.isTerminal() || consistentStages(current).contains(stage))) {
            return current;
        }
        return switch (stage) {
            case APPLICATION_RECEIVED -> ApplicationStatus.SUBMITTED;
            case INITIAL_SCREENING, PHONE_SCREENING -> ApplicationStatus.SCREENING;
            // Not COMPLETED: reaching an interview stage says one is due, not that it was held.
            case FIRST_INTERVIEW, TECHNICAL_ASSESSMENT, SECOND_INTERVIEW, PANEL_INTERVIEW,
                    MANAGER_INTERVIEW, FINAL_INTERVIEW -> ApplicationStatus.INTERVIEW_SCHEDULED;
            case REFERENCE_CHECK, BACKGROUND_CHECK -> ApplicationStatus.REFERENCE_CHECK;
            case OFFER_PREPARATION -> ApplicationStatus.OFFER_PENDING;
            case OFFER_EXTENDED, OFFER_NEGOTIATION -> ApplicationStatus.OFFERED;
            case OFFER_ACCEPTED -> ApplicationStatus.OFFER_ACCEPTED;
            case HIRED -> ApplicationStatus.HIRED;
            case WITHDRAWN -> ApplicationStatus.WITHDRAWN;
            case OFFER_DECLINED -> ApplicationStatus.OFFER_DECLINED;
            case REJECTED, NO_SHOW, DUPLICATE -> ApplicationStatus.REJECTED;
        };
    }

    /**
     * Whether this application's stage needs to move to agree with the given status.
     *
     * <p>A null stage counts as needing alignment: an application with no stage at all cannot be
     * said to be at a consistent one.
     */
    public static boolean needsAlignment(PipelineStage current, ApplicationStatus status) {
        return current == null || !consistentStages(status).contains(current);
    }
}
