package com.arthmatic.shumelahire.service.scoring;

import java.util.EnumMap;
import java.util.Map;

/**
 * Per-band category weights for the Overall Score — the exact percentages read off the real IDC
 * "TA Integrated Matrix" template's weighting table (columns K-O: S-Band/A-Band/P-Band/M-Band/
 * Heads). Deploy-time constants, not a per-tenant setting: IDC's own template treats these as
 * fixed, not something a recruiter tunes per requisition.
 */
public final class RequisitionBandWeights {

    /** One category's share of the Overall Score, 0.0-1.0; the four always sum to 1.0. */
    public record Weights(double qualifications, double experience, double assessments, double interview) {
        public Weights {
            double sum = qualifications + experience + assessments + interview;
            if (Math.abs(sum - 1.0) > 0.0001) {
                throw new IllegalArgumentException("Category weights must sum to 1.0, got " + sum);
            }
        }
    }

    private static final Map<RequisitionBand, Weights> WEIGHTS = new EnumMap<>(RequisitionBand.class);
    static {
        WEIGHTS.put(RequisitionBand.STANDARD, new Weights(0.10, 0.25, 0.20, 0.45));
        WEIGHTS.put(RequisitionBand.MANAGEMENT, new Weights(0.10, 0.20, 0.30, 0.40));
        WEIGHTS.put(RequisitionBand.EXECUTIVE, new Weights(0.10, 0.20, 0.40, 0.30));
    }

    private RequisitionBandWeights() {
    }

    public static Weights forBand(RequisitionBand band) {
        return WEIGHTS.get(band);
    }
}
