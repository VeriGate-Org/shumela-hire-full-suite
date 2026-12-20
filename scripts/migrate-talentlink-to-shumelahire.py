#!/usr/bin/env python3
"""
TalentLink -> ShumelaHire migration transform (register item #10, IDC talent response).

Reads IDC's real TalentLink extract (Data Mapping spec + sample exports) and produces
ShumelaHire-entity-shaped JSON, one file per target table, for review before any load step.

Deliberately DRY RUN ONLY: this script never writes to DynamoDB or any live system. Loading
real candidate/applicant data into a tenant is a separate, higher-stakes step that needs its
own explicit go-ahead (tenant, environment, PII-encryption key) — not something to fold into
a transform script run against a sample extract.

Fixes the 7 engineering-only items flagged against the TalentLink Data Mapping spec (none of
these needed IDC's input — see weekly-checkin-agenda.md item #10):
  1. T05 salaryMax was mapped to the same source column as salaryMin ('Salary Min') in the spec.
     Fixed here to read 'Salary - Max'.
  2. T07 address/location were both mapped to the identical full concatenation. Fixed: address
     is the full address, location is City+Region only.
  3. T06 screening questions are modelled per-jobPostingId, but TalentLink's real screening
     mechanism is one fixed, IDC-wide application form. Fixed: one hardcoded question set,
     cloned onto every migrated job posting.
  4. T12 interviews assumed a direct TalentLink "interview" record. Real data models this as a
     generic 14-slot step sequence per application; fixed by scanning every step slot and
     filtering on Type == 'Interview'.
  5. The other step types in that same sequence (Shortlist, Prescreening, Background/MIE
     Checks, Request Additional Information, Salary Recommendations, Talent Acquisition
     Approval/Memorandum, Panel Feedback Review) have no target table in the 14-sheet schema.
     Fixed: folded into pipeline_transitions as generic history entries instead of dropped.
  6. T13/T13a (interview feedback/scores) have no identifiable TalentLink source at all —
     deliberately NOT populated; ShumelaHire starts clean on structured feedback going forward.
  7. T04 requisition approvals assumed "1 Step approval"; real data has up to N steps. Fixed:
     step count is detected dynamically from the columns present, not assumed to be 1.

Additional fix (found 20 Dec, after the original 7 above): T03/T05 ids were both derived from
Opening ID alone. One requisition is re-posted many times in the real extract (this sample: up
to 18 rows for a single Opening ID) — fine for T03, where one row per requisition is correct
anyway, but it meant T05 silently collapsed 495 real, distinct job postings onto 79 ids,
overwriting 416 of them. Fixed: T05 now keys off the real 'Job Posting Id' column (present on
492 of 495 rows); T03 now explicitly dedupes to one row per Opening ID — the row with the
latest 'Job last update date' — instead of whichever row happened to be processed last.

Run: python3 scripts/migrate-talentlink-to-shumelahire.py
"""
import json
import os
import re
import uuid
import hashlib
import warnings
from datetime import datetime

import pandas as pd

warnings.filterwarnings("ignore")

SAMPLE_DIR = os.environ.get(
    "TALENTLINK_SAMPLE_DIR",
    "/Users/arthurmanena/Downloads/14-TalentLink-Extract-Templates/New folder/Sample Data",
)
OUTPUT_DIR = os.environ.get(
    "MIGRATION_OUTPUT_DIR",
    "/private/tmp/claude-501/-Users-arthurmanena/830a87e6-6659-4154-820a-e58866b2ab2e/scratchpad/talentlink-migration-output",
)
NAMESPACE = uuid.UUID("c6a1a0a0-1dc9-4b6b-9f3a-5b5a1b5a0a01")  # fixed, arbitrary — only for determinism

findings = []  # human-readable notes on data-availability gaps found while transforming


def note(msg):
    findings.append(msg)


def det_id(kind, natural_key):
    """Deterministic id so re-running the transform on the same extract is idempotent."""
    seed = f"talentlink:{kind}:{natural_key}"
    return str(uuid.UUID(hashlib.sha256(seed.encode()).hexdigest()[:32]))


def s(val):
    """Normalise a pandas cell to a clean string or None."""
    if val is None:
        return None
    if isinstance(val, float) and pd.isna(val):
        return None
    if pd.isna(val) if not isinstance(val, (list, dict)) else False:
        return None
    text = str(val).strip()
    return text if text and text.lower() != "nan" else None


def iso(val):
    if val is None or (isinstance(val, float) and pd.isna(val)):
        return None
    ts = pd.to_datetime(val, errors="coerce")
    if pd.isna(ts):
        return None
    return ts.strftime("%Y-%m-%dT%H:%M:%S")


def ts_or_min(val):
    """Parses a cell to a comparable timestamp, treating missing/unparseable as earliest.

    Plain ``pd.to_datetime(val, errors="coerce") or pd.Timestamp.min`` is wrong here: NaT is
    truthy in Python (``bool(pd.NaT) is True``), so ``or`` never falls through to the default.
    """
    parsed = pd.to_datetime(val, errors="coerce")
    return parsed if pd.notna(parsed) else pd.Timestamp.min


def write_json(name, rows):
    path = os.path.join(OUTPUT_DIR, f"{name}.json")
    with open(path, "w") as f:
        json.dump(rows, f, indent=2, default=str)
    print(f"  wrote {len(rows):>6} rows -> {path}")


# ---------------------------------------------------------------------------
# T03 / T05 — Requisitions and Job Postings (fix #1: salaryMax column bug)
# ---------------------------------------------------------------------------

EMPLOYMENT_TYPE_MAP = {
    "Permanent": "FULL_TIME",
    "Graduate": "INTERNSHIP",
}


def map_employment_type(contract_type):
    if contract_type is None:
        return None, None
    if contract_type in EMPLOYMENT_TYPE_MAP:
        return EMPLOYMENT_TYPE_MAP[contract_type], None
    if "Fixed Term" in contract_type:
        return "CONTRACT", None
    return "CONTRACT", f"unmapped Contract Type '{contract_type}', defaulted to CONTRACT"


REQ_STATUS_MAP = {
    "Open": "APPROVED",
    "Closed / Filled": "APPROVED",
    "Closed": "APPROVED",
    "On Hold": "APPROVED",
    "On Hold HM Delay": "APPROVED",
    "Cancelled": "REJECTED",
}


def transform_requisitions_and_postings(req_df):
    postings = []
    rows_by_opening = {}  # opening_id -> [(row, posting_id, posting_created_ts), ...]
    unmapped_statuses, unmapped_employment = set(), set()
    fallback_posting_ids = 0

    for idx, row in req_df.iterrows():
        opening_id = s(row.get("Opening ID"))
        if opening_id is None:
            continue

        job_posting_id = s(row.get("Job Posting Id"))
        if job_posting_id is not None:
            posting_id = det_id("job_posting", job_posting_id)
        else:
            # Rare (3 of 495 rows in this sample): a requisition approved but never actually
            # posted has no TalentLink Job Posting Id at all. Falls back to a row-position key
            # so it still gets its own id rather than colliding with a real posting.
            posting_id = det_id("job_posting", f"{opening_id}:row{idx}")
            fallback_posting_ids += 1

        contract_type = s(row.get("Contract Type"))
        employment_type, emp_warn = map_employment_type(contract_type)
        if emp_warn:
            unmapped_employment.add(contract_type)

        job_status = s(row.get("Job Status"))
        req_status = REQ_STATUS_MAP.get(job_status)
        if job_status is not None and req_status is None:
            unmapped_statuses.add(job_status)
            req_status = "APPROVED"

        # FIX #1: salaryMax reads 'Salary - Max', not 'Salary - Min' (the spec's own bug).
        salary_min = s(row.get("Salary - Min"))
        salary_max = s(row.get("Salary - Max"))

        department = s(row.get("Organisation Name Level 2")) or s(row.get("Organisation Name Level 3")) \
            or s(row.get("Organisation Name Level 1"))

        # TalentLink's real export has no granular office/city location field — only Country.
        location = s(row.get("Country"))

        description_parts = [s(row.get(f"Description {i}")) for i in range(1, 8)]
        description = "\n\n".join(p for p in description_parts if p)

        req_id = det_id("requisition", opening_id)

        creator = f"{s(row.get('Posting creation user firstname')) or ''}".strip() or None
        postings.append({
            "id": posting_id,
            "requisitionId": req_id,
            "tl_openingId": opening_id,
            "title": s(row.get("Job Advertisement title")) or s(row.get("Job Title")),
            "department": department,
            "location": location,
            "employmentType": employment_type,
            "tl_grade": s(row.get("IDC Job Grade")),
            # experienceLevel/description/responsibilities/requirements/qualifications/benefits/
            # minEducationLevel/requiredSkills: the mapping spec itself flags these as needing
            # IDC's manual breakdown of the job-description text — not a column mapping at all.
            # Carried through as the raw concatenated description only; left for the same manual
            # pass the spec already calls for.
            "description": description or None,
            "salaryMin": salary_min,
            "salaryMax": salary_max,  # FIX #1
            "salaryCurrency": s(row.get("Currency")),
            "positionsAvailable": s(row.get("Headcount")),
            "channelInternal": s(row.get("Sourcing Channel Type")) == "Internal site",
            "channelExternal": s(row.get("Sourcing Channel Type")) in ("External site", "Job Board"),
            "externalJobBoards": s(row.get("Sourcing Channel Name")),
            "status": s(row.get("Job Posting Status")),
            "publishedAt": iso(row.get("Job Posting Start Date")),
            "applicationDeadline": iso(row.get("Job Posting End Date")),
            "closedAt": iso(row.get("Job Posting End Date")),
            "createdBy": creator,
            "approvedBy": None,  # no "Approver Full Name" column present on this export
            "createdAt": iso(row.get("Posting creation date")),
        })

        rows_by_opening.setdefault(opening_id, []).append(
            (row, posting_id, row.get("Posting creation date")))

    # One row per Opening ID, not per source row: the requisition itself is a single record
    # that TalentLink re-posts many times (up to 18x for one Opening ID in this sample). The
    # canonical row is the one with the latest "Job last update date" — the most current state
    # of the requisition — rather than whichever row the loop above happened to visit last.
    requisitions = []
    opening_to_posting_id = {}
    for opening_id, entries in rows_by_opening.items():
        canonical_row = max(entries, key=lambda e: ts_or_min(e[0].get("Job last update date")))[0]

        created_by = (f"{s(canonical_row.get('Creation user first name')) or ''} "
                      f"{s(canonical_row.get('Creation user last name')) or ''}").strip() or None

        requisitions.append({
            "id": det_id("requisition", opening_id),
            "tl_openingId": opening_id,
            "jobTitle": s(canonical_row.get("Job Title")),
            "department": s(canonical_row.get("Organisation Name Level 2"))
                or s(canonical_row.get("Organisation Name Level 3"))
                or s(canonical_row.get("Organisation Name Level 1")),
            "location": s(canonical_row.get("Country")),
            "employmentType": map_employment_type(s(canonical_row.get("Contract Type")))[0],
            "salaryMin": s(canonical_row.get("Salary - Min")),
            "salaryMax": s(canonical_row.get("Salary - Max")),  # FIX #1
            "description": "\n\n".join(
                p for p in (s(canonical_row.get(f"Description {i}")) for i in range(1, 8)) if p) or None,
            "status": REQ_STATUS_MAP.get(s(canonical_row.get("Job Status")), "APPROVED"),
            "createdBy": created_by,
            "createdAt": iso(canonical_row.get("Job Creation Date")),
            "updatedAt": iso(canonical_row.get("Job last update date")),
            "tl_jobGrade": s(canonical_row.get("IDC Job Grade")),
        })

        # TalentLink's Applications export carries only Opening ID, never a Job Posting Id, so
        # an application can't be linked to the exact posting/channel it actually came through
        # — only to "the requisition" in aggregate. Approximated here by the most recently
        # created posting for that requisition; this is a genuine upstream data gap, not
        # something a smarter rule can fully resolve. See the FIX note below.
        opening_to_posting_id[opening_id] = max(
            entries, key=lambda e: ts_or_min(e[2]))[1]

    if fallback_posting_ids:
        note(f"JobPosting.id: {fallback_posting_ids} of {sum(len(v) for v in rows_by_opening.values())} "
             f"rows had no 'Job Posting Id' at all (requisition approved but never actually "
             f"posted) — fell back to a row-position key so they still get a unique id.")
    note(f"FIX (found 20 Dec): Requisition/JobPosting ids were both derived from Opening ID "
         f"alone, so one requisition's many postings collapsed onto a single id in both tables "
         f"— harmless for Requisition (one row per Opening ID is correct) but silent data loss "
         f"for JobPosting, where {sum(len(v) for v in rows_by_opening.values())} real distinct "
         f"postings were collapsing onto {len(rows_by_opening)} ids. Fixed: JobPosting now keys "
         f"off the real 'Job Posting Id' column; Requisition now explicitly dedupes to one row "
         f"per Opening ID (latest 'Job last update date' wins) instead of last-row-wins.")
    note("Application.jobPostingId: TalentLink's Applications export has no Job Posting Id, "
         "only Opening ID, so an application is linked to the most recently created posting "
         "for its requisition as an approximation, not the exact posting it was actually "
         "submitted against. Open question for Tebogo if this granularity matters to IDC.")

    if unmapped_employment:
        note(f"Requisition.employmentType: Contract Type value(s) with no exact enum match, "
             f"defaulted to CONTRACT: {sorted(unmapped_employment)}")
    if unmapped_statuses:
        note(f"Requisition.status: Job Status value(s) with no mapping, defaulted to APPROVED: "
             f"{sorted(unmapped_statuses)}")
    if req_df["Salary - Min"].notna().sum() == 0:
        note("Requisition/JobPosting salaryMin/salaryMax: FIX #1 now reads the correct column "
             "('Salary - Max', not 'Salary - Min' for both), but in this particular sample "
             "extract 'Salary - Min'/'Salary - Max' are empty on every one of the 495 rows — "
             "the fix is unverifiable against this sample and needs re-checking once a sample "
             "with real salary data is available.")
    note("Requisition/JobPosting.location: TalentLink's real export has no office/city field, "
         "only 'Country' — location is coarser than the mapping spec implied.")
    note("JobPosting experienceLevel/responsibilities/requirements/qualifications/benefits/"
         "minEducationLevel/requiredSkills: no source column exists; the spec itself flags these "
         "as needing a manual breakdown of the free-text job description, not a column mapping.")

    return requisitions, postings, opening_to_posting_id


# ---------------------------------------------------------------------------
# T04 — Requisition approvals (fix #7: N steps, not 1)
# ---------------------------------------------------------------------------

def transform_approvals(approval_df, requisition_ids_by_opening):
    step_numbers = sorted({
        int(m.group(1))
        for col in approval_df.columns
        if (m := re.match(r"Step (\d+) - Name$", col))
    })
    note(f"RequisitionApproval: detected {len(step_numbers)} approval step slot(s) in the real "
         f"extract's schema (steps {step_numbers}) — the mapping spec's own comment assumed "
         f"exactly 1. In this sample, only step 1 actually has data on any row (steps 2/3 exist "
         f"as columns but are empty on all 79 requisitions) — the fix handles N steps correctly, "
         f"but N>1 is unverified until a sample with a multi-step chain is available.")

    approvals = []
    for _, row in approval_df.iterrows():
        opening_id = s(row.get("Opening ID"))
        req_id = requisition_ids_by_opening.get(opening_id)
        if req_id is None:
            continue

        for n in step_numbers:
            step_name = s(row.get(f"Step {n} - Name")) if f"Step {n} - Name" in approval_df.columns else None
            status = s(row.get(f"Step {n} - Status"))
            approver = s(row.get(f"Step {n} - Approver 1"))
            completed = iso(row.get(f"Step {n} - Completion Date"))
            submitted = iso(row.get(f"Step {n} - Submit Date"))
            if step_name is None and status is None and approver is None:
                continue  # this row simply doesn't have this many steps

            approvals.append({
                "requisitionId": req_id,
                "stepNumber": n,
                "stepName": step_name,
                "approverId": None,  # only a plain display name is exported, no email/login
                "approverName": approver,
                "decision": status,
                "decidedAt": completed or submitted,
                "comments": None,  # not exported
            })

    note("RequisitionApproval.approverId: TalentLink exports only the approver's display name, "
         "not an email/login — left unresolved rather than guessing a user match.")
    return approvals


# ---------------------------------------------------------------------------
# T07 / T08 — Applicants and demographics (fix #2: address vs location)
# ---------------------------------------------------------------------------

def join_address(row):
    parts = [s(row.get(c)) for c in ("Address", "Address 2", "City", "Region", "Post Code", "Country")]
    return ", ".join(p for p in parts if p) or None


def join_location(row):
    parts = [s(row.get(c)) for c in ("City", "Region")]
    return ", ".join(p for p in parts if p) or None


def pick_demographic(row, pif_col, div_col):
    pif_val = s(row.get(pif_col))
    div_val = s(row.get(div_col))
    if pif_val and div_val and pif_val != div_val:
        return pif_val, True  # PIF wins by default; flagged for human review
    return pif_val or div_val, False


def transform_applicants(cand_df):
    applicants, demographics = [], []
    conflict_count = 0

    for _, row in cand_df.iterrows():
        cand_id = s(row.get("Candidate ID"))
        if cand_id is None:
            continue
        app_id = det_id("applicant", cand_id)

        gender, g_conflict = pick_demographic(
            row, "IDC Interim PIF / Gender", "IDC Diversity Questionnaire / Gender")
        race, r_conflict = pick_demographic(
            row, "IDC Interim PIF / Ethnicity", "IDC Diversity Questionnaire / Ethnicity")
        disability, d_conflict = pick_demographic(
            row, "IDC Interim PIF / Do you have a disability?",
            "IDC Diversity Questionnaire / Do you have a disability?")
        has_conflict = g_conflict or r_conflict or d_conflict
        if has_conflict:
            conflict_count += 1

        applicants.append({
            "id": app_id,
            "tl_candidateId": cand_id,
            "name": s(row.get("First Name")),
            "surname": s(row.get("Last Name")),
            "email": s(row.get("Email Address")),
            "phone": s(row.get("Mobile Phone Number")),
            "homePhone": s(row.get("Home Phone Number")),
            "idPassportNumber": s(row.get("IDC Interim PIF / ID / Passport number")),
            "citizenshipStatus": s(row.get("IDC Interim PIF / Are you a South African citizen or do you have Permanent Residency?")),
            "workPermitStatus": s(row.get("IDC Interim PIF / Do you have a work permit or are you eligible to work in South Africa")),
            "address": join_address(row),      # FIX #2: full address
            "location": join_location(row),    # FIX #2: narrower — City/Region only
            # education/experience/skills/linkedinUrl/portfolioUrl/nationality/highestQualification/
            # qualificationName/currentJobTitle/yearsInCurrentRole/source: no corresponding column
            # exists anywhere in the real Candidates export (confirmed against all 32 columns) —
            # left null rather than guessed.
            "source": None,
            "tl_isInternalEmployee": s(row.get("Candidate Type")) == "Employee",
            "createdAt": iso(row.get("Candidate Creation Date")),
            "updatedAt": iso(row.get("Candidate Last Update Date")),
            "demographicsConsent": None,  # no consent record anywhere in TalentLink — open with Tebogo
            "demographicsConsentDate": None,
        })

        demographics.append({
            "applicantId": app_id,
            "gender": gender,
            "race": race,
            "disabilityStatus": disability,
            "tl_demographicsSourceConflict": has_conflict,  # flagged for human review, not resolved here
        })

    note(f"Applicant demographics: {conflict_count} candidate(s) have a PIF/Diversity-Questionnaire "
         f"answer that disagrees — PIF value kept by default, each flagged via "
         f"tl_demographicsSourceConflict=true pending Tebogo's answer (register #10b).")
    note("Applicant.education/experience/skills/linkedinUrl/portfolioUrl/nationality/"
         "highestQualification/qualificationName/currentJobTitle/yearsInCurrentRole/source: "
         "no matching column exists anywhere in the real Candidates export — left null.")
    note("Applicant.demographicsConsent(Date): no consent record exists in TalentLink for this "
         "POPIA special-category data — left null, open question with Tebogo (register #10b).")

    return applicants, demographics


# ---------------------------------------------------------------------------
# T09 — Applications (withdrawal vs rejection disambiguated from the text itself)
# ---------------------------------------------------------------------------

APP_STATUS_MAP = {
    "New": "SUBMITTED",
    "Open": "SUBMITTED",
    "In Process": "SCREENING",
    "Rejected": "REJECTED",
    "Hired": "HIRED",
}


def transform_applications(app_df, opening_to_posting_id):
    applications = []
    unmapped_statuses = set()
    withdrawal_count = 0

    for _, row in app_df.iterrows():
        app_id = s(row.get("Application ID"))
        if app_id is None:
            continue
        cand_id = s(row.get("Candidate ID"))
        opening_id = s(row.get("Opening ID"))

        rejection_reason = s(row.get("Reason of Rejection"))
        raw_status = s(row.get("Application Status"))
        status = APP_STATUS_MAP.get(raw_status)
        if raw_status is not None and status is None:
            unmapped_statuses.add(raw_status)

        withdrawal_reason, withdrawn_at = None, None
        if rejection_reason and "withdr" in rejection_reason.lower():
            # TalentLink has no separate withdrawal status — it hides inside the rejection-reason
            # text. Recovered here instead of silently mapping every withdrawal to REJECTED.
            withdrawal_reason = rejection_reason
            rejection_reason = None
            withdrawn_at = iso(row.get("Application Last Update Date"))
            status = "WITHDRAWN"
            withdrawal_count += 1

        applications.append({
            "id": det_id("application", app_id),
            "tl_applicationId": app_id,
            "applicantId": det_id("applicant", cand_id) if cand_id else None,
            "jobPostingId": opening_to_posting_id.get(opening_id),
            "submittedAt": iso(row.get("Application Creation Date")),
            "applicationSource": s(row.get("Sourcing Channel Name")) or s(row.get("Sourcing Channel Type")),
            "status": status or "SUBMITTED",
            "rejectionReason": rejection_reason,
            "withdrawalReason": withdrawal_reason,
            "withdrawnAt": withdrawn_at,
            "updatedAt": iso(row.get("Application Last Update Date")),
            # rating/screeningNotes/salaryExpectation/availabilityDate/coverLetter/tl_agencyId/
            # pipelineStageEnteredAt: no source column exists — confirmed N/A per the spec itself.
        })

    if unmapped_statuses:
        note(f"Application.status: raw TalentLink value(s) with no mapping: {sorted(unmapped_statuses)}")
    note(f"Application: recovered {withdrawal_count} withdrawal(s) that TalentLink had folded into "
         f"'Reason of Rejection' text (no separate Withdrawn status in the raw data) by matching "
         f"on the word 'withdr' in that field.")
    note("Application.status: TalentLink's own status vocabulary (New/Open/In Process/Rejected/"
         "Hired) is coarser than ShumelaHire's ApplicationStatus enum — 'In Process' is mapped to "
         "SCREENING as a conservative default; finer pipeline position comes from "
         "pipeline_transitions/interviews instead of this field.")

    return applications


# ---------------------------------------------------------------------------
# T10 — Pipeline transitions: the 15 "first date changed to X" columns...
# ---------------------------------------------------------------------------

STATUS_DATE_COLUMNS = [
    "First date when Status changed to Open",
    "First date when Status changed to In Process",
    "First date when Status changed to Offered",
    "First date when Status changed to Hired",
    "First date when Status changed to Rejected",
    "First date when Status changed to Closed",
    "First date when Status changed to Auto-Closed",
    "First date when Status changed to Offer Accepted",
    "First date when Status changed to Withdrawn",
    "First date when Status changed to Cancelled",
    "First date when Status changed to Completed",
    "First date when Status changed to Offer Declined",
    "First date when Status changed to Offer approved",
    "First date when Status changed to Offer not approved",
]


def transform_pipeline_from_status_dates(app_df):
    transitions = []
    for _, row in app_df.iterrows():
        app_id = s(row.get("Application ID"))
        if app_id is None:
            continue

        events = []
        for col in STATUS_DATE_COLUMNS:
            ts = iso(row.get(col)) if col in app_df.columns else None
            if ts:
                to_stage = col.replace("First date when Status changed to ", "")
                events.append((ts, to_stage))
        events.sort(key=lambda e: e[0])

        prev_stage = None
        for ts, to_stage in events:
            transitions.append({
                "applicationId": det_id("application", app_id),
                "fromStage": prev_stage,
                "toStage": to_stage,
                "createdAt": ts,
                "createdBy": None,
                "reason": None,
                "notes": None,
                "source": "status_date_column",
            })
            prev_stage = to_stage
    return transitions


# ---------------------------------------------------------------------------
# T10 (fix #5) + T12 (fix #4) — Selection process step slots
# ---------------------------------------------------------------------------

def detect_step_slots(sel_df, max_steps=20):
    slots = []
    for n in range(1, max_steps + 1):
        name_col = f"Step {n} - Name"
        if name_col not in sel_df.columns:
            continue
        slots.append({
            "n": n,
            "name": name_col,
            "type": f"Step {n} - Type",
            "status": f"Step {n} - Status",
            "decision": f"Step {n} - Decision",
            "submit": f"Step {n} - Submit Date",
            "due": f"Step {n} - Due Date",
            "completion": f"Step {n} - Completion Date",
            "closing": f"Step {n} - Closing Date",
            "meeting_start": f"Step {n} - Meeting start time",
            "meeting_end": f"Step {n} - Meeting end time",
            "meeting_location": f"Step {n} - Meeting location",
            "meeting_date": f"Step {n} - Meeting / Scheduling Date",
            "lead_last": f"Step {n} - Lead Interviewer Last name",
            "lead_first": f"Step {n} - Lead Interviewer First name",
            "interviewers": f"Step {n} - Interviewers",
        })
    return slots


def get(row, df, col):
    return s(row.get(col)) if col in df.columns else None


def map_interview_round(step_name):
    if step_name == "Interview 1":
        return "FIRST_ROUND"
    if step_name == "Interview 2":
        return "SECOND_ROUND"
    return "FIRST_ROUND"


INTERVIEW_STATUS_MAP = {
    "Completed": "COMPLETED",
    "Cancelled": "CANCELLED",
    "In Progress": "IN_PROGRESS",
    "Pending": "SCHEDULED",
}


def transform_selection_process(sel_df):
    """FIX #4: scan every step slot and filter on Type == 'Interview' rather than assuming a
    fixed step number. FIX #5: every other step type becomes a pipeline_transitions entry
    instead of being silently dropped."""
    slots = detect_step_slots(sel_df)
    note(f"Selection process: detected {len(slots)} step slot(s) per application row in the "
         f"real extract (up to Step {slots[-1]['n'] if slots else 0}).")

    interviews, transitions = [], []
    unmapped_decisions = set()

    for _, row in sel_df.iterrows():
        app_id = s(row.get("Application ID"))
        if app_id is None:
            continue

        prev_name = None
        for slot in slots:
            step_name = get(row, sel_df, slot["name"])
            step_type = get(row, sel_df, slot["type"])
            status = get(row, sel_df, slot["status"])
            decision = get(row, sel_df, slot["decision"])
            if step_name is None and step_type is None and status is None:
                continue

            completed = get(row, sel_df, slot["completion"])
            submitted = get(row, sel_df, slot["submit"])
            due = get(row, sel_df, slot["due"])
            when = completed or submitted or due

            if step_type == "Interview":
                scheduled = (get(row, sel_df, slot["meeting_date"])
                             or get(row, sel_df, slot["meeting_start"])
                             or submitted)
                lead_first = get(row, sel_df, slot["lead_first"])
                lead_last = get(row, sel_df, slot["lead_last"])
                interviewer_name = " ".join(p for p in (lead_first, lead_last) if p) or None

                interviews.append({
                    "applicationId": det_id("application", app_id),
                    "title": step_name,
                    "type": None,  # no PHONE/VIDEO/IN_PERSON signal in the source data
                    "round": map_interview_round(step_name),
                    "status": INTERVIEW_STATUS_MAP.get(status, "SCHEDULED"),
                    "scheduledAt": iso(scheduled) if scheduled else None,
                    "location": get(row, sel_df, slot["meeting_location"]),
                    "interviewerName": interviewer_name,
                    "additionalInterviewers": get(row, sel_df, slot["interviewers"]),
                    "completedAt": iso(completed) if completed else None,
                    "cancelledAt": iso(when) if status == "Cancelled" and when else None,
                    "tl_decision": decision,
                    # feedback/rating/communicationSkills/technicalSkills/culturalFit/
                    # recommendation: FIX #6 — deliberately not populated, no source exists.
                })
            else:
                # FIX #5 — fold every non-interview step into pipeline_transitions instead of
                # dropping it (Shortlist, Prescreening, Background/MIE Checks, Request Additional
                # Information, Salary Recommendations, Talent Acquisition Approval/Memorandum,
                # Panel Feedback Review, CV Review, etc.)
                transitions.append({
                    "applicationId": det_id("application", app_id),
                    "fromStage": prev_name,
                    "toStage": step_name,
                    "createdAt": iso(when) if when else None,
                    "createdBy": None,
                    "reason": decision,
                    "notes": status,
                    "source": "selection_process_step",
                })
                if decision:
                    unmapped_decisions.add(decision)

            prev_name = step_name or prev_name

    if unmapped_decisions:
        note(f"Selection-process step decisions carried through as free text on "
             f"pipeline_transitions.reason (no enum to map onto): {sorted(unmapped_decisions)[:10]}"
             + (" ..." if len(unmapped_decisions) > 10 else ""))
    note("Interview.type (PHONE/VIDEO/IN_PERSON/...): no signal exists in the selection-process "
         "export to distinguish these — left null rather than guessed.")
    note("InterviewFeedback/InterviewScore (T13/T13a): FIX #6 — no structured rating, weighted "
         "criteria, or communication/technical/cultural-fit scores found anywhere in the source; "
         "only a Decision value and a feedback-provided date exist. Not populated — ShumelaHire "
         "starts clean on structured interview feedback going forward.")

    return interviews, transitions


# ---------------------------------------------------------------------------
# T06 — Screening questions (fix #3): one fixed form, cloned per posting
# ---------------------------------------------------------------------------

FIXED_QUESTION_SET = [
    ("first_name", "First name", "TEXT", True),
    ("last_name", "Last name", "TEXT", True),
    ("email", "Email address", "EMAIL", True),
    ("alt_email", "Alternative email", "EMAIL", False),
    ("mobile_phone", "Phone (Mobile)", "PHONE", True),
    ("home_phone", "Phone (Home)", "PHONE", False),
    ("citizenship", "Are you a South African citizen or do you have Permanent Residency?", "YES_NO", True),
    ("id_passport", "ID / Passport number", "TEXT", True),
    ("work_permit", "Do you have a work permit or are you eligible to work in South Africa", "YES_NO", False),
    ("permit_expiry", "Permit expiry date", "DATE", False),
    ("ethnicity", "Ethnicity", "DROPDOWN", True),
    ("gender", "Gender", "DROPDOWN", True),
    ("disability", "Do you have a disability?", "YES_NO", True),
    ("disability_details", "If disabled, please specify the nature of your disability?", "TEXT", True),
    ("nationality", "Nationality", "DROPDOWN", True),
    ("qualification", "Qualification Completed", "DROPDOWN", True),
    ("qualification_name", "Name of Highest Qualification Completed", "TEXT", False),
    ("current_job_title", "Current Job Title", "TEXT", False),
    ("years_in_role", "Total years in current job title", "DROPDOWN", True),
    ("source", "How did you hear about us?", "DROPDOWN", True),
    ("cv", "Attached CV", "FILE_UPLOAD", True),
    ("privacy", "Data Privacy Statement", "YES_NO", True),
]


def transform_screening_questions(job_posting_ids):
    """FIX #3: TalentLink's real screening mechanism is one fixed, IDC-wide application form
    (confirmed against Generic_Form_Answers_Sample.xlsx), not a per-posting dynamic set. Since
    ShumelaHire's ScreeningQuestion requires a jobPostingId, the fixed set is cloned onto every
    migrated posting rather than mapped from any per-posting TalentLink data (none exists)."""
    questions = []
    for posting_id in job_posting_ids:
        for order, (key, text, qtype, required) in enumerate(FIXED_QUESTION_SET):
            questions.append({
                "id": det_id("screening_question", f"{posting_id}:{key}"),
                "jobPostingId": posting_id,
                "questionText": text,
                "questionType": qtype,
                "isRequired": required,
                "displayOrder": order,
                "isActive": True,
                "tl_formFieldKey": key,
            })
    note(f"ScreeningQuestion: FIX #3 — cloned the one fixed IDC application form "
         f"({len(FIXED_QUESTION_SET)} questions) onto all {len(job_posting_ids)} migrated job "
         f"postings, since TalentLink has no per-posting question data at all.")
    note("ScreeningAnswer (T11): no per-candidate answers to this form exist anywhere in the "
         "sample extract (the Generic Form Answers workbook is a field-definition spec, not "
         "captured answer data) — T11 cannot be populated from what we have; need to confirm "
         "with IDC whether a separate per-candidate answer export exists.")

    return questions


# ---------------------------------------------------------------------------
# T01 — Users (role left unset where ambiguous — see register #10c, pending Tebogo)
# ---------------------------------------------------------------------------

def transform_users(user_df):
    users = []
    blank_role_count = 0
    for _, row in user_df.iterrows():
        email = s(row.get("Email"))
        if email is None:
            continue
        role_raw = s(row.get("Recruitment Role"))
        if role_raw is None:
            blank_role_count += 1

        users.append({
            "id": det_id("user", email),
            "firstName": s(row.get("First Name")),
            "lastName": s(row.get("Last Name")),
            "email": email,
            "tl_portal": s(row.get("Portal")),
            "tl_recruitmentRole": role_raw,
            "role": None,  # deliberately not defaulted from Portal — open question, register #10c
            "department": s(row.get("Organization")),
            "enabled": s(row.get("Status")) == "Active",
            "lastLogin": iso(row.get("Last login date")),
        })

    note(f"User.role: {blank_role_count}/{len(users)} users have no explicit Recruitment Role — "
         f"left null rather than defaulting from Portal (MSS/Advanced), since that mapping is "
         f"exactly what's been asked of Tebogo (register #10c). tl_portal/tl_recruitmentRole are "
         f"carried through raw so the real load step can apply whatever answer comes back.")
    return users


# ---------------------------------------------------------------------------
# T02 — Departments: no org master data exists in this extract at all
# ---------------------------------------------------------------------------

def transform_departments():
    note("Department (T02): no departments extract exists at all — only a flat Organization "
         "string per user and three Organisation Name levels per requisition, no code/name/"
         "parentCode tree. Not fabricated here; open question with Tebogo (register #10a).")
    return []


# ---------------------------------------------------------------------------

def main():
    os.makedirs(OUTPUT_DIR, exist_ok=True)
    print("TalentLink -> ShumelaHire migration transform")
    print(f"Source: {SAMPLE_DIR}")
    print(f"Output: {OUTPUT_DIR}  (dry run — nothing written to any live system)")
    print()

    req_df = pd.read_excel(os.path.join(SAMPLE_DIR, "IDC_Sample_Requisitions_202612180904.xlsx"))
    approval_df = pd.read_excel(os.path.join(SAMPLE_DIR, "IDC_Sample_Job_Approval_Process_202612180903.xlsx"))
    cand_df = pd.read_excel(os.path.join(SAMPLE_DIR, "IDC_Sample_Candidates_202612180806.xlsx"))
    app_df = pd.read_excel(os.path.join(SAMPLE_DIR, "IDC_Sample_Applications_202612180758.xlsx"))
    sel_df = pd.read_excel(os.path.join(SAMPLE_DIR, "IDC_Sample_Selection_Proccess_202612180853.xlsx"))
    user_df = pd.read_excel(os.path.join(SAMPLE_DIR, "user_list_202612141007.xls"))

    print("Transforming...")
    departments = transform_departments()
    requisitions, postings, opening_to_posting_id = transform_requisitions_and_postings(req_df)
    requisition_ids_by_opening = {r["tl_openingId"]: r["id"] for r in requisitions}
    approvals = transform_approvals(approval_df, requisition_ids_by_opening)
    applicants, demographics = transform_applicants(cand_df)
    applications = transform_applications(app_df, opening_to_posting_id)
    pipeline_from_status = transform_pipeline_from_status_dates(app_df)
    interviews, pipeline_from_selection = transform_selection_process(sel_df)
    pipeline_transitions = pipeline_from_status + pipeline_from_selection
    screening_questions = transform_screening_questions([p["id"] for p in postings])
    users = transform_users(user_df)

    print()
    print("Writing output...")
    write_json("T01_users", users)
    write_json("T02_departments", departments)
    write_json("T03_requisitions", requisitions)
    write_json("T04_requisition_approvals", approvals)
    write_json("T05_job_postings", postings)
    write_json("T06_screening_questions", screening_questions)
    write_json("T07_applicants", applicants)
    write_json("T08_applicant_demographics", demographics)
    write_json("T09_applications", applications)
    write_json("T10_pipeline_transitions", pipeline_transitions)
    write_json("T12_interviews", interviews)

    print()
    print("=" * 72)
    print("FINDINGS / DATA-AVAILABILITY NOTES")
    print("=" * 72)
    for i, f in enumerate(findings, 1):
        print(f"{i:>2}. {f}")
    with open(os.path.join(OUTPUT_DIR, "FINDINGS.txt"), "w") as fh:
        fh.write("\n\n".join(findings))
    print()
    print(f"({len(findings)} findings written to FINDINGS.txt alongside the JSON output)")


if __name__ == "__main__":
    main()
