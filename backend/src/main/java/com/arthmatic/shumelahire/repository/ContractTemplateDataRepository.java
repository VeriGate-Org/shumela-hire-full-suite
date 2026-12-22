package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.ContractTemplate;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the ContractTemplate entity — see
 * {@link ContractTemplate} for the one-active-revision-per-kind discipline this repository
 * enforces.
 */
public interface ContractTemplateDataRepository {

    Optional<ContractTemplate> findById(String id);

    /** The tenant's currently active revision for a document kind, if one has ever been saved.
     *  Empty for a brand-new tenant — callers fall back to {@link ContractTemplate#defaultFor}. */
    Optional<ContractTemplate> findActiveByDocumentKind(ContractDocumentKind documentKind);

    /** Every revision ever saved for a document kind, newest first. */
    List<ContractTemplate> findByDocumentKind(ContractDocumentKind documentKind);

    ContractTemplate save(ContractTemplate entity);
}
