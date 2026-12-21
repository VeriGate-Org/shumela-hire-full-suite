package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.ReferenceCheckTemplate;

import java.util.Optional;

/**
 * Storage-agnostic repository interface for the ReferenceCheckTemplate entity — one active
 * template per tenant, no versioning. See {@link ReferenceCheckTemplate}.
 */
public interface ReferenceCheckTemplateDataRepository {

    /** The tenant's active template, if one has ever been saved. Empty for a brand-new tenant —
     *  callers fall back to {@code ReferenceCheckTemplate.defaultQuestions()}. */
    Optional<ReferenceCheckTemplate> findActive();

    ReferenceCheckTemplate save(ReferenceCheckTemplate entity);
}
