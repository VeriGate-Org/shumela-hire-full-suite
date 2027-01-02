#!/usr/bin/env python3
"""
Extract IDC's reference ("fact") data from the TalentLink exports into one JSON file.

Register #138. Arthur asked what fact data we have — departments, salary bands and the like. The
answer turned out to be "a great deal, from the TalentLink exports, except the one thing named in
the question". This script is the extraction, kept as code rather than a hand-typed file so the
dataset can be regenerated when IDC sends a fresher export, and so every value is traceable to a
column in a named file rather than to somebody's memory.

Sources (defaults point at where the 18 Dec 2026 exports actually sit):
  IDC_Sample_Requisitions_*.xlsx   — org structure, grades, contract types, EEA levels, locations
  IDC_Sample_Candidates_*.xlsx     — ethnicity, gender, disability, candidate type/status
  IDC Qualifications Framework_.xlsx — band → minimum qualification → years of experience

Usage:
  python3 scripts/extract-idc-reference-data.py [--out path/to/idc-reference-data.json]

Deliberately does NOT write to DynamoDB. Seeding is a separate step with its own script, because
extracting from a client's export and writing to a live tenant are different acts with different
blast radii.
"""
import argparse
import json
import os
import sys
from collections import Counter
from datetime import datetime, timezone

try:
    import pandas as pd
except ImportError:
    sys.exit("pandas is required: pip3 install pandas openpyxl xlrd")

SAMPLE_DIR = os.environ.get(
    "TALENTLINK_SAMPLE_DIR",
    "/Users/arthurmanena/Downloads/14-TalentLink-Extract-Templates/New folder/Sample Data",
)
TEMPLATE_DIR = os.environ.get(
    "IDC_TEMPLATE_DIR",
    "/Users/arthurmanena/Documents/01 arthmatic/02 - projects/idc - talent response/"
    "Talent Acquisition Templates",
)

REQUISITIONS = "IDC_Sample_Requisitions_202612180904.xlsx"
CANDIDATES = "IDC_Sample_Candidates_202612180806.xlsx"
QUALIFICATIONS = "IDC Qualifications Framework_.xlsx"


def distinct(series, source_column, source_file):
    """Distinct non-blank values, with the counts that show how well populated the column is."""
    cleaned = series.dropna().astype(str).str.strip()
    cleaned = cleaned[cleaned != ""]
    counts = Counter(cleaned)
    return {
        "source": {"file": source_file, "column": source_column},
        "populated": int(len(cleaned)),
        "total_rows": int(len(series)),
        "distinct": len(counts),
        "values": [{"value": v, "count": int(n)} for v, n in
                   sorted(counts.items(), key=lambda kv: (-kv[1], kv[0]))],
    }


def extract_requisitions(path):
    df = pd.read_excel(path)
    f = os.path.basename(path)
    out = {}
    for key, column in [
        ("divisions", "Organisation Name Level 2"),
        ("sub_units", "Organisation Name Level 3"),
        ("job_grades", "IDC Job Grade"),
        ("contract_types", "Contract Type"),
        ("occupational_levels_eea", "Occupational Level (EEA)"),
        ("regions", "Region"),
        ("locations", "Location"),
        ("countries", "Country"),
        ("job_statuses", "Job Status"),
        ("job_posting_statuses", "Job Posting Status"),
        ("sourcing_channel_types", "Sourcing Channel Type"),
    ]:
        out[key] = distinct(df[column], column, f)

    # The question that prompted all this. Recorded as an explicit finding rather than an absent
    # key, so "we have no salary bands" is something the dataset states rather than something a
    # reader has to notice.
    out["salary_bands"] = {
        "source": {"file": f, "column": "Salary - Min / Salary - Max"},
        "populated": int(df["Salary - Min"].notna().sum()),
        "total_rows": int(len(df)),
        "distinct": 0,
        "values": [],
        "note": (
            "Both columns exist and are empty on every row. TalentLink gives the grade structure "
            "with no rand values attached. The two 'IDC Salary Template' PDFs are candidate "
            "disclosure forms — what a candidate currently earns — not IDC's band table. Salary "
            "band figures have to come from IDC."
        ),
    }
    return out


def extract_candidates(path):
    df = pd.read_excel(path)
    f = os.path.basename(path)
    return {
        key: distinct(df[column], column, f)
        for key, column in [
            ("ethnicity", "IDC Interim PIF / Ethnicity"),
            ("gender", "IDC Interim PIF / Gender"),
            ("disability", "IDC Interim PIF / Do you have a disability?"),
            ("candidate_types", "Candidate Type"),
            ("candidate_statuses", "Candidate Status"),
            ("candidate_regions", "Region"),
        ]
    }


def extract_qualifications(path):
    """Band → minimum qualification → years of experience."""
    df = pd.read_excel(path, header=1).iloc[:, 1:]
    df.columns = ["role", "band", "minimum_qualification", "years_of_experience"]
    rows = []
    for _, r in df.iterrows():
        role = str(r["role"]).strip() if pd.notna(r["role"]) else ""
        band = str(r["band"]).strip() if pd.notna(r["band"]) else ""
        # Section headers ("Executives", "M-Bands") carry a role and nothing else; the trailing
        # free-text caveat carries no band either. Both are skipped.
        if not role or not band or role.lower() == "role":
            continue
        rows.append({
            "role": role,
            "band": band,
            "minimum_qualification": str(r["minimum_qualification"]).strip(),
            "years_of_experience": str(r["years_of_experience"]).strip(),
        })
    return {
        "source": {"file": os.path.basename(path), "column": "Role / IDC Job Band / Minimum Qualifications / Years of Experience"},
        "rows": rows,
    }


def band_discrepancy(requisition_grades, qualification_rows):
    """
    The two sources disagree about which bands exist, and that has to be visible.

    Requisitions are what IDC actually recruits against; the framework is what IDC published. A
    seed built from either alone would bake in a set matching neither, so the dataset carries both
    and names the difference instead of quietly choosing.
    """
    in_requisitions = {v["value"].replace(" Band", "").replace("-Band", "").strip()
                       for v in requisition_grades["values"]}
    in_framework = set()
    for row in qualification_rows:
        for part in row["band"].split("/"):
            if part.strip():
                in_framework.add(part.strip())
    return {
        "in_requisitions_only": sorted(in_requisitions - in_framework),
        "in_framework_only": sorted(in_framework - in_requisitions),
        "in_both": sorted(in_requisitions & in_framework),
        "note": (
            "Requisitions are live recruiting data; the framework is the published policy. "
            "Neither is automatically authoritative — IDC needs to say which governs before these "
            "are seeded as a controlled list."
        ),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", default=os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "data", "idc-reference-data.json"))
    args = parser.parse_args()

    req_path = os.path.join(SAMPLE_DIR, REQUISITIONS)
    cand_path = os.path.join(SAMPLE_DIR, CANDIDATES)
    qual_path = os.path.join(TEMPLATE_DIR, QUALIFICATIONS)

    missing = [p for p in (req_path, cand_path, qual_path) if not os.path.exists(p)]
    if missing:
        sys.exit("Source file(s) not found:\n  " + "\n  ".join(missing)
                 + "\n\nSet TALENTLINK_SAMPLE_DIR and/or IDC_TEMPLATE_DIR.")

    requisitions = extract_requisitions(req_path)
    candidates = extract_candidates(cand_path)
    qualifications = extract_qualifications(qual_path)

    dataset = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "generated_by": "scripts/extract-idc-reference-data.py (register #138)",
        "sources": {
            "requisitions": {"file": REQUISITIONS, "rows": requisitions["divisions"]["total_rows"]},
            "candidates": {"file": CANDIDATES, "rows": candidates["ethnicity"]["total_rows"]},
            "qualifications_framework": {"file": QUALIFICATIONS,
                                         "rows": len(qualifications["rows"])},
        },
        "organisation": {
            "divisions": requisitions["divisions"],
            "sub_units": requisitions["sub_units"],
        },
        "grading": {
            "job_grades": requisitions["job_grades"],
            "qualifications_framework": qualifications,
            "band_discrepancy": band_discrepancy(requisitions["job_grades"],
                                                 qualifications["rows"]),
            "salary_bands": requisitions["salary_bands"],
        },
        "employment": {
            "contract_types": requisitions["contract_types"],
            "occupational_levels_eea": requisitions["occupational_levels_eea"],
        },
        "geography": {
            "countries": requisitions["countries"],
            "regions": requisitions["regions"],
            "locations": requisitions["locations"],
            "candidate_regions": candidates["candidate_regions"],
        },
        "workflow_vocabularies": {
            "job_statuses": requisitions["job_statuses"],
            "job_posting_statuses": requisitions["job_posting_statuses"],
            "sourcing_channel_types": requisitions["sourcing_channel_types"],
            "candidate_types": candidates["candidate_types"],
            "candidate_statuses": candidates["candidate_statuses"],
        },
        "employment_equity": {
            "ethnicity": candidates["ethnicity"],
            "gender": candidates["gender"],
            "disability": candidates["disability"],
        },
    }

    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    with open(args.out, "w") as fh:
        json.dump(dataset, fh, indent=2, ensure_ascii=False)
        fh.write("\n")

    print(f"Wrote {args.out}")
    for group, sets in dataset.items():
        if not isinstance(sets, dict) or group in ("sources",):
            continue
        for name, payload in sets.items():
            if isinstance(payload, dict) and "distinct" in payload:
                print(f"  {group}.{name}: {payload['distinct']} distinct "
                      f"({payload['populated']}/{payload['total_rows']} rows populated)")


if __name__ == "__main__":
    main()
