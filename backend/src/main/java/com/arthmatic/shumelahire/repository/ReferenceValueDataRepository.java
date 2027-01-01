package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.ReferenceListType;
import com.arthmatic.shumelahire.entity.ReferenceValue;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository for {@link ReferenceValue}.
 *
 * <p>Register #139. Every read is tenant-scoped by the base repository's partition key, which is
 * what keeps uThukela's {@code B3/C1/C2/C3} grades invisible to IDC and IDC's {@code A/M/M1/P/S}
 * invisible to uThukela.
 */
public interface ReferenceValueDataRepository {

    Optional<ReferenceValue> findById(String id);

    ReferenceValue save(ReferenceValue entity);

    List<ReferenceValue> saveAll(List<ReferenceValue> entities);

    void deleteById(String id);

    List<ReferenceValue> findAll();

    /** Every value in one list, active and retired, in display order. */
    List<ReferenceValue> findByListType(ReferenceListType listType);

    /**
     * The values a user may choose from — active only, in display order.
     *
     * <p>Separate from {@link #findByListType} on purpose: a picker offers the active set, while an
     * admin screen and any record rendering a retired value need the whole list.
     */
    List<ReferenceValue> findActiveByListType(ReferenceListType listType);

    /**
     * One exact value in one list, whether active or not.
     *
     * <p>What validation will read when it is switched on — and why it is a lookup rather than a
     * scan of {@link #findActiveByListType}: "is this permitted" and "is this known" are different
     * questions, and a record holding a retired value must still load.
     */
    Optional<ReferenceValue> findByListTypeAndValue(ReferenceListType listType, String value);

    /** Values sitting beneath another — IDC's sub-units under their divisions. */
    List<ReferenceValue> findByParentId(String parentId);
}
