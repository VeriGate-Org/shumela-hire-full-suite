/**
 * The administration console's tiles.
 *
 * <p>Seventeen admin pages and no front door — every other area of this product has one. The
 * useful question in administration is not "what is here" but <em>"is anything wrong"</em>, so the
 * tiles are ordered by whether something is, not alphabetically.
 *
 * <p><b>A tile never claims a figure the home page cannot cheaply get.</b> Each count below comes
 * from a call that page already had to make, or it is omitted. Three figures the design drew are
 * omitted for exactly that reason — see {@link OMITTED}.
 */

/** How urgently a tile wants attention. Decides the order and the tone. */
export type TileState = 'wrong' | 'attention' | 'settled' | 'unknown';

export interface ConsoleTile {
  id: string;
  label: string;
  href: string;
  /**
   * The permission this area needs.
   *
   * <p>The console is offered to ADMIN and HR_MANAGER, who can reach different subsets of it — so
   * the two roles see different consoles rather than one of them seeing tiles that lead to a
   * refusal.
   */
  permission: string;
  /**
   * The module feature this area needs, if any.
   *
   * <p>The sidebar entries these tiles replaced were feature-gated. Without carrying that here, a
   * tenant that does not license POPIA compliance, custom branding, document templates, company
   * documents or document retention would be shown a door to a page they had never had an entry
   * for.
   */
  feature?: string;
  /** What this area holds, in a phrase. */
  description: string;
  /** What is true right now, or null when the figure could not be read. */
  detail: string | null;
  state: TileState;
}

/**
 * Figures the design drew that this page does not show, and why.
 *
 * <p>Recorded rather than silently dropped: each is a real measure somebody may ask for again, and
 * the reason it is absent is the useful part.
 */
export const OMITTED: Record<string, string> = {
  'role permissions — last changed':
    'AdminController hardcodes createdAt and lastModified to "2024-01-01T00:00:00" for every role, '
    + 'so any date shown here would be fabricated by the API rather than read.',
  'company documents — awaiting acknowledgement':
    'Acknowledgements are exposed per document at /{id}/acknowledgements, so a tenant-wide count '
    + 'costs one request per document.',
  'document retention — policies with no period set':
    'No field on the policy distinguishes "not set" from "set to zero".',
  'reference lists — lists populated':
    'The useful figure is how many of the lists have any values, which is the difference between '
    + 'this area doing something and being inert. /api/reference-lists returns only which lists '
    + 'exist — always five — so the count costs one request per list type, nearly doubling what '
    + 'this page fetches. Omitted on the same grounds as the acknowledgement count above.',
};

/**
 * Every administration area, and what it takes to see one.
 *
 * <p>Declared here rather than inline in the page so it can be checked. These replaced nine
 * sidebar entries, and the alignment between who could see those entries and what the backend
 * actually permits was covered by a test — that check has to follow the areas, not be lost with
 * the entries.
 *
 * <p>The order here is irrelevant: the console sorts by whether something is wrong.
 */
export interface AdminArea {
  id: string;
  label: string;
  href: string;
  description: string;
  permission: string;
  feature?: string;
}

export const ADMIN_AREAS: AdminArea[] = [
  {
    id: 'compliance',
    label: 'Compliance',
    href: '/admin/compliance',
    description: 'POPIA consents, data-subject requests and retention reminders',
    permission: 'manage_compliance',
    feature: 'POPIA_COMPLIANCE',
  },
  {
    id: 'departments',
    label: 'Departments',
    href: '/admin/departments',
    description: 'The organisational units vacancies are raised against',
    permission: 'manage_departments',
  },
  {
    id: 'reference-lists',
    label: 'Reference lists',
    href: '/admin/reference-lists',
    description: 'The values job grade, work location and contract type may hold',
    // ADMIN only, the same narrowing departments carries: the values a field may hold is tenant
    // configuration rather than HR work. The backend still admits HR_MANAGER to the write
    // endpoints, so this narrows the console door, not the capability.
    permission: 'manage_reference_lists',
  },
  {
    id: 'company-documents',
    label: 'Company documents',
    href: '/admin/company-documents',
    description: 'Policies staff acknowledge',
    permission: 'manage_company_documents',
    feature: 'COMPANY_DOCUMENTS',
  },
  {
    id: 'permissions',
    label: 'Role permissions',
    href: '/admin/permissions',
    description: 'What each role may see and do',
    permission: 'manage_permissions',
  },
  {
    id: 'retention',
    label: 'Document retention',
    href: '/admin/document-retention',
    description: 'How long each document type is kept before disposal',
    permission: 'manage_company_documents',
    feature: 'DOCUMENT_RETENTION',
  },
  {
    id: 'custom-fields',
    label: 'Custom fields',
    href: '/settings/custom-fields',
    description: 'Extra fields captured on records in this tenant',
    permission: 'custom_fields:manage',
  },
  {
    id: 'reference-check-questions',
    label: 'Reference check questions',
    href: '/settings/reference-check-questions',
    description: 'The question set asked of every referee in this tenant',
    permission: 'reference_check_questions:manage',
  },
  {
    id: 'interview-questions',
    label: 'Interview question bank',
    href: '/settings/interview-questions',
    description: 'Technical and behavioural question sets interview panels score against',
    permission: 'interview_questions:manage',
  },
  {
    id: 'interview-guides',
    label: 'Interview guide library',
    href: '/admin/interview-guides',
    description: 'Reusable interview guides panels work from, versioned in place',
    permission: 'interview_guides:manage',
  },
  {
    id: 'document-templates',
    label: 'Document templates',
    href: '/admin/document-templates',
    description: 'Templates used to generate offers and letters',
    permission: 'manage_permissions',
    feature: 'DOCUMENT_TEMPLATES',
  },
  {
    id: 'email-templates',
    label: 'Email templates',
    href: '/admin/email-templates',
    description: 'What candidates and staff receive for each notification',
    // HR_MANAGER-reachable, unlike document-templates: the backend controller admits ADMIN and
    // HR_MANAGER both (register #141's own scoping decision — email copy is HR's day-to-day work,
    // not tenant configuration), so this needs its own permission rather than manage_permissions.
    permission: 'email_templates:manage',
  },
  {
    id: 'contract-templates',
    label: 'Contract templates',
    href: '/admin/contract-templates',
    description: 'The clause library behind offer letters and service contracts',
    // HR_MANAGER-reachable, same call as email templates: the backend controller was widened
    // from ADMIN-only to admit HR_MANAGER too.
    permission: 'contract_templates:manage',
  },
  {
    id: 'audit-logs',
    label: 'Audit log',
    href: '/admin/audit-logs',
    description: 'Every recorded action, append-only',
    permission: 'view_audit_logs',
  },
  {
    id: 'branding',
    label: 'Branding',
    href: '/admin/branding',
    description: 'Logo and colours applied across the tenant',
    permission: 'manage_permissions',
    feature: 'CUSTOM_BRANDING',
  },
];

/** The area with this id, for a page building its tile. */
export function area(id: string): AdminArea {
  const found = ADMIN_AREAS.find((a) => a.id === id);
  if (!found) throw new Error(`No admin area called ${id}`);
  return found;
}

const ORDER: Record<TileState, number> = { wrong: 0, attention: 1, unknown: 2, settled: 3 };

/** Ordered by whether something is wrong, then by label so the order is stable. */
export function orderTiles(tiles: ConsoleTile[]): ConsoleTile[] {
  return [...tiles].sort(
    (a, b) => ORDER[a.state] - ORDER[b.state] || a.label.localeCompare(b.label),
  );
}

export interface DsarLike {
  status?: string;
  dueDate?: string | null;
}

/** Requests still open — neither completed nor rejected. */
export function openRequests(requests: DsarLike[]): DsarLike[] {
  return requests.filter((request) => {
    const status = (request.status ?? '').toUpperCase();
    return status !== 'COMPLETED' && status !== 'REJECTED';
  });
}

/**
 * Open requests already past their due date.
 *
 * <p>Derived rather than read: {@code getDsarStats()} returns totals by status and no overdue
 * count. It is worth the derivation — under POPIA a data-subject request has a 30-day statutory
 * deadline, and "7 open" is a workload where "3 past the deadline" is a finding.
 */
export function overdueRequests(requests: DsarLike[], now: number = Date.now()): DsarLike[] {
  return openRequests(requests).filter((request) => {
    if (!request.dueDate) return false;
    const due = new Date(request.dueDate).getTime();
    return !Number.isNaN(due) && due < now;
  });
}

/**
 * The compliance tile's sentence.
 *
 * @param truncated whether more requests exist than were fetched, in which case the count is a
 *                  floor and says so rather than being presented as a total
 */
export function complianceDetail(
  requests: DsarLike[],
  truncated: boolean,
  now: number = Date.now(),
): { detail: string; state: TileState } {
  const open = openRequests(requests).length;
  const overdue = overdueRequests(requests, now).length;

  if (overdue > 0) {
    return {
      detail: `${truncated ? 'at least ' : ''}${overdue} request${overdue === 1 ? '' : 's'} past the 30-day statutory deadline`,
      state: 'wrong',
    };
  }
  if (open > 0) {
    return {
      detail: `${open} open request${open === 1 ? '' : 's'}, none past its deadline`,
      state: 'attention',
    };
  }
  return { detail: 'No open requests', state: 'settled' };
}

/** A plain count, or the reason there is not one. Never renders a failed read as zero. */
export function countDetail(
  count: number | null,
  singular: string,
  plural: string,
): { detail: string | null; state: TileState } {
  if (count === null) return { detail: null, state: 'unknown' };
  if (count === 0) return { detail: `No ${plural}`, state: 'attention' };
  return { detail: `${count} ${count === 1 ? singular : plural}`, state: 'settled' };
}
