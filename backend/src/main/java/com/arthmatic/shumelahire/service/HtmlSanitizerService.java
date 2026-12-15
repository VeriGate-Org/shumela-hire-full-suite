package com.arthmatic.shumelahire.service;

import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;
import org.springframework.stereotype.Service;

/**
 * The backend-side defense-in-depth sanitizer for every stored rich-text field (job postings,
 * requisitions, job profiles, job ad templates). The frontend sanitizes on save too, but that pass
 * runs in the caller's own browser and proves nothing against a direct API call, so this is the
 * authoritative layer. The allowlist must stay in sync with the frontend's
 * src/lib/richText.ts sanitizeHtmlForRender — both only ever need to admit what the minimal
 * bold/italic/list editor can produce, plus h3/h4 for the Job-Profile flattening case.
 */
@Service
public class HtmlSanitizerService {

    private final PolicyFactory policy = new HtmlPolicyBuilder()
            .allowElements("p", "br", "strong", "b", "em", "i", "ul", "ol", "li", "h3", "h4")
            .toFactory();

    public String sanitize(String html) {
        if (html == null) {
            return null;
        }
        return policy.sanitize(html);
    }
}
