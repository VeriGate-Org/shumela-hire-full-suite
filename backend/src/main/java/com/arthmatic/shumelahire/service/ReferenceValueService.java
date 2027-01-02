package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.ReferenceListType;
import com.arthmatic.shumelahire.entity.ReferenceValue;
import com.arthmatic.shumelahire.repository.ReferenceValueDataRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * The tenant's reference lists.
 *
 * <p>Register #139. Arthur asked for the lookup tables; this is them. <b>What is deliberately not
 * here is enforcement.</b> Nothing in this service is wired into the write path of Requisition,
 * Application, JobPosting or anything else — the lists exist, can be read and can be maintained,
 * and the free-text fields carry on accepting what they always have.
 *
 * <p>That split is the point. Creating the lists is additive and safe to do on a live system;
 * switching on validation changes what twenty entities will accept on write, which is a different
 * decision taken on a different day. {@link #permits} is written and tested so that when the switch
 * is thrown there is one definition of "permitted" rather than twenty.
 */
@Service
public class ReferenceValueService {

    private static final Logger logger = LoggerFactory.getLogger(ReferenceValueService.class);

    @Autowired
    private ReferenceValueDataRepository referenceValueRepository;

    @Autowired
    private AuditLogService auditLogService;

    /** Everything in a list, retired values included — what an admin screen shows. */
    public List<ReferenceValue> list(ReferenceListType listType) {
        return referenceValueRepository.findByListType(listType);
    }

    /** What a picker offers: active only, in display order. */
    public List<ReferenceValue> options(ReferenceListType listType) {
        return referenceValueRepository.findActiveByListType(listType);
    }

    /** Values beneath another — IDC's sub-units under their divisions. */
    public List<ReferenceValue> children(String parentId) {
        return referenceValueRepository.findByParentId(parentId);
    }

    /**
     * Whether a value may be entered against a list today.
     *
     * <p>Not called by anything yet, and that is deliberate — see the class note. It is written now
     * so the rule lives in one place before twenty call sites need it, and so the behaviour that
     * matters most is already pinned: <b>an empty list permits everything</b>.
     *
     * <p>That is not a loophole, it is the only safe default. A tenant that has not configured its
     * grades must not find every requisition refused because a list it has never seen is empty.
     * Enforcement arrives when a list has been populated, which is a thing somebody does on
     * purpose.
     */
    public boolean permits(ReferenceListType listType, String value) {
        if (value == null || value.isBlank()) {
            // Whether the field itself is required is the field's business, not the list's.
            return true;
        }
        List<ReferenceValue> active = referenceValueRepository.findActiveByListType(listType);
        if (active.isEmpty()) {
            return true;
        }
        return active.stream().anyMatch(v -> v.getValue() != null
                && v.getValue().equalsIgnoreCase(value.trim()));
    }

    /** The permitted values, for an error message that tells the user what they may type. */
    public List<String> permittedValues(ReferenceListType listType) {
        return options(listType).stream().map(ReferenceValue::getValue).toList();
    }

    public ReferenceValue create(ReferenceValue value, String actor) {
        requireValue(value);
        referenceValueRepository.findByListTypeAndValue(value.getListType(), value.getValue())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException(
                            "\"" + value.getValue() + "\" is already in the "
                            + value.getListType().getDisplayName().toLowerCase() + " list"
                            + (Boolean.FALSE.equals(existing.getIsActive())
                                    ? " — it is retired, and can be reinstated instead." : "."));
                });
        if (value.getParentId() != null && !value.getListType().supportsHierarchy()) {
            throw new IllegalArgumentException(
                    value.getListType().getDisplayName() + " values do not nest.");
        }

        ReferenceValue saved = referenceValueRepository.save(value);
        audit(actor, "REFERENCE_VALUE_ADDED", saved,
                "Added \"" + saved.getValue() + "\" to " + saved.getListType().getDisplayName());
        return saved;
    }

    public ReferenceValue update(String id, ReferenceValue changes, String actor) {
        ReferenceValue existing = referenceValueRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Reference value not found: " + id));

        // The stored value is what records already hold, so it is not editable — renaming it would
        // silently orphan every record pointing at the old spelling. The label is how a list is
        // re-worded without touching history.
        if (changes.getLabel() != null) {
            existing.setLabel(changes.getLabel());
        }
        if (changes.getDisplayOrder() != null) {
            existing.setDisplayOrder(changes.getDisplayOrder());
        }
        if (changes.getParentId() != null) {
            if (!existing.getListType().supportsHierarchy()) {
                throw new IllegalArgumentException(
                        existing.getListType().getDisplayName() + " values do not nest.");
            }
            if (id.equals(changes.getParentId())) {
                throw new IllegalArgumentException("A value cannot sit beneath itself.");
            }
            existing.setParentId(changes.getParentId());
        }
        existing.setUpdatedAt(LocalDateTime.now());

        ReferenceValue saved = referenceValueRepository.save(existing);
        audit(actor, "REFERENCE_VALUE_UPDATED", saved,
                "Updated \"" + saved.getValue() + "\" in " + saved.getListType().getDisplayName());
        return saved;
    }

    /**
     * Retire a value, or bring it back.
     *
     * <p>Never a delete. Records already holding the value must keep rendering it — a trail that
     * has to explain a decision taken two years ago cannot have the vocabulary removed underneath
     * it. Retiring takes it out of the picker and leaves history intact.
     */
    public ReferenceValue setActive(String id, boolean active, String actor) {
        ReferenceValue existing = referenceValueRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Reference value not found: " + id));
        existing.setIsActive(active);
        existing.setUpdatedAt(LocalDateTime.now());

        ReferenceValue saved = referenceValueRepository.save(existing);
        audit(actor, active ? "REFERENCE_VALUE_REINSTATED" : "REFERENCE_VALUE_RETIRED", saved,
                (active ? "Reinstated \"" : "Retired \"") + saved.getValue() + "\" in "
                        + saved.getListType().getDisplayName());
        return saved;
    }

    private void requireValue(ReferenceValue value) {
        if (value.getListType() == null) {
            throw new IllegalArgumentException("A reference value belongs to a list.");
        }
        if (value.getValue() == null || value.getValue().isBlank()) {
            throw new IllegalArgumentException("A reference value is required.");
        }
    }

    private void audit(String actor, String action, ReferenceValue value, String details) {
        try {
            auditLogService.logUserAction(actor, action, "REFERENCE_VALUE", value.getId(), details);
        } catch (Exception e) {
            // Editing a list is not worth failing because the trail could not be written; the
            // service logs the cause itself.
            logger.warn("Could not audit {} for reference value {}", action, value.getId(), e);
        }
    }

    /** Exposed for the seeder, which needs to know whether a value is already present. */
    public Optional<ReferenceValue> find(ReferenceListType listType, String value) {
        return referenceValueRepository.findByListTypeAndValue(listType, value);
    }
}
