package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the DelinquentRegisterEntry entity (register #17).
 */
public interface DelinquentRegisterDataRepository {

    Optional<DelinquentRegisterEntry> findById(String id);

    DelinquentRegisterEntry save(DelinquentRegisterEntry entity);

    List<DelinquentRegisterEntry> saveAll(List<DelinquentRegisterEntry> entities);

    void deleteById(String id);

    boolean existsById(String id);

    /** The O(1) lookup the check path needs. */
    Optional<DelinquentRegisterEntry> findByIdNumber(String idNumber);

    /** Every entry for the current tenant — used by replaceRegister() to find what to prune. */
    List<DelinquentRegisterEntry> findAll();
}
