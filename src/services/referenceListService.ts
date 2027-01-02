import { apiFetch } from '@/lib/api-fetch';

/**
 * The tenant's controlled lists.
 *
 * <p>Register #140, wiring the tables register #139 built. Until this existed the API at
 * `/api/reference-lists` had no caller at all — a complete backend with no consumer.
 *
 * <p><b>Ids are UUID strings.</b> `Department.id` next door is a `number`, and copying that shape
 * onto a UUID is how `Number(id)` reaches `NaN` and a control goes quietly inert instead of
 * failing — a defect this codebase has already fixed four times in one file. Nothing here coerces
 * an id.
 */

export type ReferenceListTypeName =
  | 'JOB_GRADE'
  | 'DEPARTMENT'
  | 'WORK_LOCATION'
  | 'CONTRACT_TYPE'
  | 'SOURCING_CHANNEL';

/** One list, as the API describes it. */
export interface ReferenceListMeta {
  listType: ReferenceListTypeName;
  displayName: string;
  supportsHierarchy: boolean;
}

export interface ReferenceValue {
  id: string;
  tenantId?: string;
  listType: ReferenceListTypeName;
  /**
   * What is stored on records.
   *
   * <p>Fixed once created: renaming it would orphan every record holding the old spelling, so the
   * API refuses. The label is the part a reader sees and the part that may change.
   */
  value: string;
  label?: string | null;
  displayOrder?: number | null;
  isActive?: boolean | null;
  parentId?: string | null;
  /** Where it came from — "existing tenant data (14 records)", "TalentLink export 2026-12-18". */
  source?: string | null;
  createdAt?: string;
  updatedAt?: string;
}

export interface ReferenceValueCreateRequest {
  value: string;
  label?: string;
  displayOrder?: number;
  parentId?: string | null;
}

/**
 * A list, whatever the response actually was.
 *
 * <p>The `result.content || result.data || result || []` idiom used elsewhere in this directory
 * returns the body itself when it is neither paged nor wrapped — and an object body is truthy, so
 * `{}` comes back in place of an array. The caller then reads `.length` as `undefined`, skips its
 * empty check, calls `.map` and throws.
 *
 * <p>That is not hypothetical: it took down the whole requisition form in E2E, where the catch-all
 * route fulfils unmatched requests with `{}`. A crash inside a field should never be able to cost
 * the page its Cancel button, and a reference list that cannot be understood is indistinguishable
 * from an empty one — which every caller already handles.
 */
function asArray<T>(body: unknown): T[] {
  if (Array.isArray(body)) return body as T[];
  const wrapped = (body as { content?: unknown; data?: unknown } | null)?.content
    ?? (body as { data?: unknown } | null)?.data;
  return Array.isArray(wrapped) ? (wrapped as T[]) : [];
}

/** The message the API sends when it refuses, in preference to a generic failure. */
async function refusal(response: Response, fallback: string): Promise<string> {
  try {
    const body = await response.json();
    return body?.message || body?.error || fallback;
  } catch {
    return fallback;
  }
}

export const referenceListService = {
  /** Which lists exist, and which of them nest. */
  async getLists(): Promise<ReferenceListMeta[]> {
    const response = await apiFetch('/api/reference-lists');
    if (!response.ok) return [];
    return asArray<ReferenceListMeta>(await response.json());
  },

  /**
   * One list.
   *
   * <p>Retired values are included by default. A picker wants `activeOnly`; a screen that manages
   * the list needs to see what has been retired, or reinstating is impossible.
   */
  async getValues(listType: ReferenceListTypeName, activeOnly = false): Promise<ReferenceValue[]> {
    const params = activeOnly ? '?activeOnly=true' : '';
    const response = await apiFetch(`/api/reference-lists/${listType}${params}`);
    if (!response.ok) return [];
    return asArray<ReferenceValue>(await response.json());
  },

  async getChildren(listType: ReferenceListTypeName, id: string): Promise<ReferenceValue[]> {
    const response = await apiFetch(`/api/reference-lists/${listType}/${id}/children`);
    if (!response.ok) return [];
    return asArray<ReferenceValue>(await response.json());
  },

  async create(
    listType: ReferenceListTypeName,
    body: ReferenceValueCreateRequest,
  ): Promise<ReferenceValue> {
    const response = await apiFetch(`/api/reference-lists/${listType}`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
    if (!response.ok) {
      // The duplicate refusal names whether the clash is with a retired value, which is the
      // difference between "pick another name" and "reinstate the one you have".
      throw new Error(await refusal(response, 'Failed to add value'));
    }
    return response.json();
  },

  /** Only the label and ordering are editable; the API ignores an attempt to change `value`. */
  async update(
    listType: ReferenceListTypeName,
    id: string,
    body: Partial<ReferenceValueCreateRequest>,
  ): Promise<ReferenceValue> {
    const response = await apiFetch(`/api/reference-lists/${listType}/${id}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    });
    if (!response.ok) throw new Error(await refusal(response, 'Failed to update value'));
    return response.json();
  },

  /**
   * Retire a value, or reinstate one.
   *
   * <p>There is no delete, here or in the API. Removing a value would leave every record holding it
   * pointing at something the system can no longer explain.
   */
  async setActive(
    listType: ReferenceListTypeName,
    id: string,
    active: boolean,
  ): Promise<ReferenceValue> {
    const response = await apiFetch(
      `/api/reference-lists/${listType}/${id}/active?active=${active}`,
      { method: 'POST' },
    );
    if (!response.ok) {
      throw new Error(await refusal(response, active ? 'Failed to reinstate' : 'Failed to retire'));
    }
    return response.json();
  },
};
