package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.ReferenceListType;
import com.arthmatic.shumelahire.entity.ReferenceValue;
import com.arthmatic.shumelahire.repository.ReferenceValueDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The tenant's reference lists.
 *
 * <p>Register #139. Arthur, on finding that almost every piece of IDC's reference data lands in a
 * free-text {@code String}: <em>"they should all become controlled lists"</em>.
 *
 * <p>The behaviour most worth pinning is the one that is easiest to get wrong in the other
 * direction: <b>an empty list permits everything</b>. A tenant that has never configured its grades
 * must not discover that every requisition is refused because a list it has not seen is empty.
 * Enforcement begins when somebody populates a list, which is a deliberate act.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReferenceValueServiceTest {

    @Mock private ReferenceValueDataRepository referenceValueRepository;
    @Mock private AuditLogService auditLogService;

    @InjectMocks private ReferenceValueService service;

    private ReferenceValue grade(String value, int order, boolean active) {
        ReferenceValue v = new ReferenceValue(ReferenceListType.JOB_GRADE, value, null, order);
        v.setId("rv-" + value);
        v.setIsActive(active);
        return v;
    }

    @BeforeEach
    void setUp() {
        when(referenceValueRepository.save(any(ReferenceValue.class)))
                .thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("An empty list permits anything — a tenant that has not configured one is not blocked")
    void emptyListPermitsEverything() {
        when(referenceValueRepository.findActiveByListType(ReferenceListType.JOB_GRADE))
                .thenReturn(List.of());

        assertTrue(service.permits(ReferenceListType.JOB_GRADE, "anything at all"));
    }

    @Test
    @DisplayName("Once a list is populated it constrains entry")
    void populatedListConstrains() {
        when(referenceValueRepository.findActiveByListType(ReferenceListType.JOB_GRADE))
                .thenReturn(List.of(grade("P-Band", 1, true), grade("M Band", 2, true)));

        assertTrue(service.permits(ReferenceListType.JOB_GRADE, "P-Band"));
        assertFalse(service.permits(ReferenceListType.JOB_GRADE, "D4"));
    }

    @Test
    @DisplayName("Case and surrounding space do not make a new grade")
    void matchingIsForgivingAboutCaseAndSpace() {
        when(referenceValueRepository.findActiveByListType(ReferenceListType.JOB_GRADE))
                .thenReturn(List.of(grade("P-Band", 1, true)));

        // Free text is how "P Band", "P-Band" and "p band" became three grades in the first place.
        assertTrue(service.permits(ReferenceListType.JOB_GRADE, "p-band"));
        assertTrue(service.permits(ReferenceListType.JOB_GRADE, "  P-Band  "));
    }

    @Test
    @DisplayName("A retired value is no longer permitted for new entry")
    void retiredValuesAreNotOffered() {
        when(referenceValueRepository.findActiveByListType(ReferenceListType.JOB_GRADE))
                .thenReturn(List.of(grade("P-Band", 1, true)));

        assertFalse(service.permits(ReferenceListType.JOB_GRADE, "S Band"));
    }

    @Test
    @DisplayName("An empty field is the field's business, not the list's")
    void blankIsNotTheListsConcern() {
        when(referenceValueRepository.findActiveByListType(ReferenceListType.JOB_GRADE))
                .thenReturn(List.of(grade("P-Band", 1, true)));

        assertTrue(service.permits(ReferenceListType.JOB_GRADE, null));
        assertTrue(service.permits(ReferenceListType.JOB_GRADE, "   "));
    }

    @Test
    @DisplayName("A duplicate value is refused, and says so when the clash is a retired one")
    void duplicatesAreRefused() {
        ReferenceValue retired = grade("S Band", 5, false);
        when(referenceValueRepository.findByListTypeAndValue(ReferenceListType.JOB_GRADE, "S Band"))
                .thenReturn(Optional.of(retired));

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.create(grade("S Band", 5, true), "admin-1"));

        assertTrue(thrown.getMessage().contains("retired"), thrown.getMessage());
        verify(referenceValueRepository, never()).save(any(ReferenceValue.class));
    }

    @Test
    @DisplayName("Only departments nest — a grade with a parent is refused")
    void onlyDepartmentsNest() {
        ReferenceValue nested = grade("P-Band", 1, true);
        nested.setParentId("rv-something");

        assertThrows(IllegalArgumentException.class, () -> service.create(nested, "admin-1"));
    }

    @Test
    @DisplayName("A department may sit beneath another, which is what sub-units need")
    void departmentsNest() {
        ReferenceValue subUnit = new ReferenceValue(
                ReferenceListType.DEPARTMENT, "Information Technology", null, 1);
        subUnit.setParentId("rv-technical-services");

        assertEquals("rv-technical-services", service.create(subUnit, "admin-1").getParentId());
    }

    @Test
    @DisplayName("The stored value cannot be renamed — only the label a reader sees")
    void theStoredValueIsNotEditable() {
        ReferenceValue existing = grade("P-Band", 1, true);
        when(referenceValueRepository.findById("rv-P-Band")).thenReturn(Optional.of(existing));

        ReferenceValue changes = new ReferenceValue();
        changes.setValue("Professional Band");
        changes.setLabel("Professional");

        ReferenceValue updated = service.update("rv-P-Band", changes, "admin-1");

        // Renaming the stored value would silently orphan every record holding the old spelling.
        assertEquals("P-Band", updated.getValue());
        assertEquals("Professional", updated.getLabel());
    }

    @Test
    @DisplayName("Retiring takes a value out of the picker and leaves it on the records that hold it")
    void retiringIsNotDeleting() {
        ReferenceValue existing = grade("S Band", 5, true);
        when(referenceValueRepository.findById("rv-S Band")).thenReturn(Optional.of(existing));

        ReferenceValue retired = service.setActive("rv-S Band", false, "admin-1");

        assertFalse(retired.getIsActive());
        verify(referenceValueRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("A value cannot be made its own parent")
    void noSelfParenting() {
        ReferenceValue existing = new ReferenceValue(
                ReferenceListType.DEPARTMENT, "Group Finance", null, 1);
        existing.setId("rv-gf");
        when(referenceValueRepository.findById("rv-gf")).thenReturn(Optional.of(existing));

        ReferenceValue changes = new ReferenceValue();
        changes.setParentId("rv-gf");

        assertThrows(IllegalArgumentException.class, () -> service.update("rv-gf", changes, "admin-1"));
    }

    @Test
    @DisplayName("Editing a list is audited, but a failed audit does not lose the edit")
    void auditFailureDoesNotLoseTheEdit() {
        org.mockito.Mockito.doThrow(new RuntimeException("audit unavailable"))
                .when(auditLogService).logUserAction(any(), any(), any(), any(), any());

        ReferenceValue created = service.create(grade("A Band", 1, true), "admin-1");

        assertEquals("A Band", created.getValue());
    }
}
