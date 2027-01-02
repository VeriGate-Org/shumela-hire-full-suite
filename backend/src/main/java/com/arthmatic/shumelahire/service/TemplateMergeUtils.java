package com.arthmatic.shumelahire.service;

import java.util.Map;

/**
 * {@code {{tokenName}}}-style merge-field substitution, shared by {@link ContractPdfRenderer} and
 * {@code EmailTemplateRenderer} — identical logic, no reason to diverge. Extracted from
 * {@code ContractPdfRenderer.merge} rather than duplicated.
 */
public final class TemplateMergeUtils {

    private TemplateMergeUtils() {
    }

    /** Merges {@code {{tokenName}}} placeholders in a template string against a field map,
     *  leaving unresolved tokens visible rather than silently blank — a missing merge field should
     *  be an obvious review flag in the preview, not an invisible gap. Only replaces keys present
     *  in {@code fields}; a token with no corresponding map entry at all is left untouched. */
    public static String merge(String bodyTemplate, Map<String, String> fields) {
        if (bodyTemplate == null) return "";
        String result = bodyTemplate;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            String value = entry.getValue() != null ? entry.getValue() : "";
            result = result.replace("{{" + entry.getKey() + "}}", value);
        }
        return result;
    }
}
