'use client';

import React, { useEffect, useState } from 'react';
import {
  referenceListService,
  type ReferenceListTypeName,
  type ReferenceValue,
} from '@/services/referenceListService';

interface ReferenceSelectProps {
  listType: ReferenceListTypeName;
  value: string;
  /**
   * The native change event, unwrapped.
   *
   * <p>Both branches emit the real event from a real form control, so a form's existing
   * `handleInputChange(e)` — which reads `e.target.name` and `e.target.value` — works unchanged.
   */
  onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => void;
  id: string;
  name: string;
  className?: string;
  /** Shown in free-text mode only; a select says "Select …" instead. */
  placeholder?: string;
  /** The first option when nothing is chosen — "Select Location". */
  emptyOptionLabel?: string;
  required?: boolean;
  disabled?: boolean;
  'aria-invalid'?: boolean;
  'aria-describedby'?: string;
}

/**
 * A field whose permitted values are the tenant's, when the tenant has said what they are.
 *
 * <p>Register #140. <b>An empty list renders a text input; a populated list renders a select.</b>
 * That is not a convenience — it is the UI half of the rule
 * {@code ReferenceValueService.permits()} enforces, that an empty list permits everything. A
 * {@code <select>} backed by an unseeded list is a dead control: no options, nothing selectable,
 * and every requisition blocked on a field the tenant has never configured. Falling back to free
 * text means this component can ship before any list is seeded and starts constraining the moment
 * somebody populates one.
 *
 * <p><b>A value already on the record is always offered, even when it is not in the list.</b>
 * IDC's production data holds {@code Sandton}, {@code Sandton, Gauteng} and {@code IDC Snadtom};
 * once a clean list is seeded, two of those are outside it. Dropping them would silently blank the
 * location of every requisition holding one the moment somebody opened it — turning a data-quality
 * problem into data loss. They are shown, marked, and left for somebody to correct deliberately.
 *
 * <p>Styling comes from the caller. The surrounding form owns its own look, and a control that
 * imposed its own would be the one field that looked wrong.
 */
export default function ReferenceSelect({
  listType,
  value,
  onChange,
  id,
  name,
  className,
  placeholder,
  emptyOptionLabel = 'Select…',
  required,
  disabled,
  'aria-invalid': ariaInvalid,
  'aria-describedby': ariaDescribedBy,
}: ReferenceSelectProps) {
  const [options, setOptions] = useState<ReferenceValue[] | null>(null);

  useEffect(() => {
    let cancelled = false;
    referenceListService
      .getValues(listType, true)
      .then((values) => {
        if (!cancelled) setOptions(values);
      })
      .catch(() => {
        // A list that cannot be read must not block the field. Falling back to free text is the
        // same answer as an empty list, and for the same reason: refusing entry because a lookup
        // failed would be worse than accepting an unconstrained value.
        if (!cancelled) setOptions([]);
      });
    return () => { cancelled = true; };
  }, [listType]);

  const shared = {
    id,
    name,
    value,
    onChange,
    className,
    required,
    'aria-required': required ? (true as const) : undefined,
    'aria-invalid': ariaInvalid,
    'aria-describedby': ariaDescribedBy,
  };

  // Until the list is known, the field is the text input it has always been — disabled, so a
  // keystroke cannot be swallowed by the control changing shape underneath it.
  if (options === null) {
    return <input type="text" {...shared} disabled placeholder={placeholder} />;
  }

  if (options.length === 0) {
    return <input type="text" {...shared} disabled={disabled} placeholder={placeholder} />;
  }

  const permitted = options.map((o) => o.value);
  const outOfList = value && !permitted.includes(value) ? value : null;

  return (
    <select {...shared} disabled={disabled}>
      <option value="">{emptyOptionLabel}</option>
      {outOfList && (
        // Kept selectable, not just visible: re-saving a requisition must not be the act that
        // loses a value somebody has not yet decided what to do with.
        <option value={outOfList}>{outOfList} — not in the list</option>
      )}
      {options.map((option) => (
        <option key={option.id} value={option.value}>
          {option.label || option.value}
        </option>
      ))}
    </select>
  );
}
