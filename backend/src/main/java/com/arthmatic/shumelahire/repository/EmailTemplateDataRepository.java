package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.EmailTemplate;
import com.arthmatic.shumelahire.entity.EmailTemplateKind;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the EmailTemplate entity — see {@link EmailTemplate}
 * for the one-active-revision-per-kind discipline this repository enforces.
 */
public interface EmailTemplateDataRepository {

    Optional<EmailTemplate> findById(String id);

    /** The tenant's currently active revision for a kind, if one has ever been saved. Empty only
     *  for a tenant the seeder hasn't reached yet — callers fall back to
     *  {@link EmailTemplate#defaultFor}. */
    Optional<EmailTemplate> findActiveByKind(EmailTemplateKind kind);

    /** Every revision ever saved for a kind, newest first — this list doubles as the version
     *  history view. */
    List<EmailTemplate> findByKind(EmailTemplateKind kind);

    EmailTemplate save(EmailTemplate entity);
}
