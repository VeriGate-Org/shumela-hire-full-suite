#!/usr/bin/env python3
"""
Populate a tenant's reference lists.

Register #139. The lookup tables exist; this fills them. Two sources, and the difference between
them matters:

  --from-existing   the values that tenant's own records already hold (the default)
  --from-idc-export the values in scripts/data/idc-reference-data.json, seeded INACTIVE

Seeding from existing data first is what makes this safe to run on a live tenant. Every value
already in use becomes a permitted value, so switching enforcement on later refuses nothing that
is already there. IDC's real TalentLink values go in alongside but retired, so somebody can
activate them deliberately and decide what happens to the records still pointing at the old ones.

That matters here specifically: IDC's production records carry grades 5/C4/D3/D4, TalentLink says
A/M/M1/P/S Band, and IDC's published framework says E/M2/M1/M/P/A. Three sets, no two the same.
This script does not choose between them — it makes all of them visible and lets IDC choose.

Usage:
  AWS_PROFILE=alusa-dev DYNAMODB_TABLE_NAME=shumelahire-dev-data TENANT_ID=idc \\
    python3 scripts/seed-reference-lists-dynamodb.py \\
      --from-existing --from-idc-export --list WORK_LOCATION [--dry-run]

--list seeds one list and leaves the rest alone, which is the normal case. Work location is ready;
job grade is not, because three different grade schemes are in play and seeding one as active would
make "which scheme governs" look answered. Omit --list only when you intend every list at once.

Nothing is ever overwritten: a conditional put leaves a value that is already there alone, so a
re-run cannot undo an edit somebody has made in the admin screen.
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import uuid
from collections import Counter
from datetime import datetime, timezone

TENANT_ID = os.environ.get("TENANT_ID", "idc")
REGION = os.environ.get("AWS_REGION", "af-south-1")
TABLE_NAME = os.environ.get("DYNAMODB_TABLE_NAME", "shumelahire-dev-data")
PROFILE = os.environ.get("AWS_PROFILE", "alusa-dev")

DATASET = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "data", "idc-reference-data.json")
OFFICES = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "data", "idc-office-locations.json")

now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")

# Which record attribute feeds which list, and which record types to read it from.
#
# The entity filter is not optional. `location` lives on Interview as well as Requisition and
# JobPosting, and an interview's location is a venue — "IDC Boardroom A, 19 Fredman Drive,
# Sandton" — not a place a job is based. Harvesting without the filter put boardrooms into the
# work-location list on the first dry run, which is the same conflation register #139 set out to
# avoid and would have been baked in by its own seeder.
EXISTING_FIELDS = {
    "JOB_GRADE": ("jobGrade", ("REQUISITION#", "JOB_PROFILE#", "EMPLOYEE#")),
    "DEPARTMENT": ("department", ("REQUISITION#", "JOB_POSTING#", "JOB_AD#", "APPLICATION#")),
    "WORK_LOCATION": ("location", ("REQUISITION#", "JOB_POSTING#", "JOB_AD#")),
}

# Values that are not values.
#
# The {{...}} guard is belt-and-braces, not a response to a live defect. The first dry run of this
# script offered "{{location}}" as a work location, and that was reported at the time as a
# placeholder leaking into production data. Checking it properly disproved that: every {{...}} in
# production — 30 of them, across location, intro, benefits, title, requirements and contactEmail —
# sits in a JOB_AD_TEMPLATE record, and none appears in any other record type. A template holding a
# placeholder is what a template is, and substitution is working.
#
# The real cause was the same bug as the boardrooms below: harvesting every record type. The entity
# filter already excludes templates. This guard stays because a placeholder has no business in a
# controlled list whatever put it there, but it is not defending against anything that is happening.
def is_junk(value):
    v = value.strip()
    return (not v) or (v.startswith("{{") and v.endswith("}}")) or v.lower() in {
        "all departments", "n/a", "none", "unknown", "tbc", "-"
    }

# Which part of the IDC export feeds which list.
EXPORT_SOURCES = {
    "JOB_GRADE": ("grading", "job_grades"),
    "DEPARTMENT": ("organisation", "divisions"),
    "WORK_LOCATION": ("geography", "locations"),
    "CONTRACT_TYPE": ("employment", "contract_types"),
    "SOURCING_CHANNEL": ("workflow_vocabularies", "sourcing_channel_types"),
}


def value_id(list_type, value):
    seed = f"{TENANT_ID}:REFERENCE_VALUE:{list_type}:{value}"
    return str(uuid.UUID(hashlib.sha256(seed.encode()).hexdigest()[:32]))


def item_for(list_type, value, order, active, source, label=None):
    rv_id = value_id(list_type, value)
    item = {
        "PK": {"S": f"TENANT#{TENANT_ID}"},
        "SK": {"S": f"REFERENCE_VALUE#{rv_id}"},
        "GSI1PK": {"S": f"REFLIST#{TENANT_ID}#{list_type}"},
        "GSI1SK": {"S": f"REFVALUE#{order:06d}#{value}"},
        "GSI4PK": {"S": f"REFVALUE_UNIQUE#{TENANT_ID}#{list_type}#{value}"},
        "GSI4SK": {"S": f"REFERENCE_VALUE#{rv_id}"},
        "id": {"S": rv_id},
        "tenantId": {"S": TENANT_ID},
        "listType": {"S": list_type},
        "value": {"S": value},
        "displayOrder": {"N": str(order)},
        "isActive": {"BOOL": active},
        "source": {"S": source},
        "createdAt": {"S": now_iso},
        "updatedAt": {"S": now_iso},
    }
    if label:
        item["label"] = {"S": label}
    return item


def aws(args):
    return subprocess.run(["aws"] + args + ["--region", REGION, "--profile", PROFILE],
                          capture_output=True, text=True)


def put(item):
    result = aws(["dynamodb", "put-item", "--table-name", TABLE_NAME,
                  "--condition-expression", "attribute_not_exists(PK)",
                  "--item", json.dumps(item)])
    if result.returncode == 0:
        return "created"
    if "ConditionalCheckFailedException" not in result.stderr:
        return "failed"
    # The row is already there and is left exactly as it is — except for a label it has never had.
    #
    # Never overwriting is what makes a re-run safe, and that still holds: this fills an absence,
    # it does not replace anything. Without it, a row seeded before labels existed sits beside
    # twenty-three that have one, and the picker reads "Brits, North West" next to a bare
    # "Sandton" — which looks like a data fault and is only a gap in when the row was written.
    if item.get("label"):
        patched = aws(["dynamodb", "update-item", "--table-name", TABLE_NAME,
                       "--key", json.dumps({"PK": item["PK"], "SK": item["SK"]}),
                       "--update-expression", "SET label = :l",
                       "--condition-expression", "attribute_not_exists(label)",
                       "--expression-attribute-values", json.dumps({":l": item["label"]})])
        if patched.returncode == 0:
            return "labelled"
    return "exists"


def harvest_existing(selected):
    """What this tenant's own records already use, with how often, per record type."""
    fields = {k: v for k, v in EXISTING_FIELDS.items() if k in selected}
    if not fields:
        return {}
    attributes = {a for a, _ in fields.values()}
    names = {f"#{a.lower()}": a for a in attributes}
    expr = ",".join(["PK", "SK"] + list(names.keys()))
    result = aws(["dynamodb", "scan", "--table-name", TABLE_NAME,
                  "--projection-expression", expr,
                  "--expression-attribute-names", json.dumps(names),
                  "--output", "json"])
    if result.returncode != 0:
        sys.exit(f"Could not read existing values:\n{result.stderr.strip()}")

    found = {k: Counter() for k in fields}
    skipped = Counter()
    for row in json.loads(result.stdout).get("Items", []):
        if row.get("PK", {}).get("S") != f"TENANT#{TENANT_ID}":
            continue
        sk = row.get("SK", {}).get("S", "")
        for list_type, (attribute, prefixes) in fields.items():
            if not sk.startswith(prefixes):
                continue
            v = row.get(attribute, {}).get("S")
            if not v:
                continue
            if is_junk(v):
                skipped[f"{list_type}: {v.strip()}"] += 1
                continue
            found[list_type][v.strip()] += 1

    if skipped:
        print("  skipped as not a real value:")
        for entry, n in skipped.most_common():
            print(f"    {entry}  ({n} records)")
        print()
    return found


def warn_near_duplicates(found):
    """
    Say when two values in a list look like the same thing said twice.

    <p>Not a merge. The first dry run against production turned up "Sandton", "Sandton, Gauteng"
    and "IDC Snadtom" in one list, plus "Legal" beside "Legal and Compliance" and "ICT" beside
    "Information Technology". Some of those are genuinely distinct and some are a typo, and a
    script cannot tell which — guessing would quietly rewrite somebody's data.

    <p>So they are all seeded and the likely pairs are printed. Retiring the wrong one is a
    judgement somebody makes in the admin screen, which is exactly what the screen is for.
    """
    def normalise(v):
        return "".join(ch for ch in v.lower() if ch.isalnum())

    for list_type, counts in found.items():
        values = list(counts)
        pairs = []
        for i, a in enumerate(values):
            na = normalise(a)
            for b in values[i + 1:]:
                nb = normalise(b)
                if na == nb or na.startswith(nb) or nb.startswith(na):
                    pairs.append((a, b))
        if pairs:
            print(f"  possible duplicates in {list_type} — seeded anyway, retire by hand:")
            for a, b in pairs:
                print(f"    \"{a}\"  vs  \"{b}\"")
            print()


def from_offices():
    """
    IDC's regional-office footprint, seeded ACTIVE.

    <p>Unlike the TalentLink export, this is not one candidate vocabulary among several — it is the
    list IDC publishes as where it has offices, so it is authoritative for WORK_LOCATION and goes in
    switched on.

    <p>The province becomes the label rather than part of the value. The value is what lands on
    every record and has to stay stable; the label is free to say "Phuthaditjhaba, Free State" for
    a recruiter who could not place it otherwise. Putting the province inside the value is how
    "Sandton" and "Sandton, Gauteng" became two work locations in the first place.
    """
    if not os.path.exists(OFFICES):
        sys.exit(f"{OFFICES} not found.")
    with open(OFFICES) as fh:
        data = json.load(fh)
    return [(e["value"], f"{e['value']}, {e['province']}")
            for e in data.get("locations", [])]


def from_export(selected):
    if not os.path.exists(DATASET):
        sys.exit(f"{DATASET} not found — run scripts/extract-idc-reference-data.py first.")
    with open(DATASET) as fh:
        data = json.load(fh)
    out = {}
    for list_type, (group, key) in EXPORT_SOURCES.items():
        if list_type not in selected:
            continue
        entries = data.get(group, {}).get(key, {}).get("values", [])
        out[list_type] = [e["value"] for e in entries]
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--from-existing", action="store_true",
                        help="seed the values this tenant's records already hold, active")
    parser.add_argument("--from-idc-export", action="store_true",
                        help="seed IDC's TalentLink values alongside, retired")
    parser.add_argument("--from-idc-offices", action="store_true",
                        help="seed IDC's published office footprint into WORK_LOCATION, active")
    parser.add_argument("--list", action="append", metavar="LIST_TYPE",
                        help="seed only this list; repeatable. Default: every list")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    if not (args.from_existing or args.from_idc_export or args.from_idc_offices):
        parser.error("choose at least one of --from-existing / --from-idc-export / "
                     "--from-idc-offices")

    # Seeding one list at a time is the normal case, not the exception.
    #
    # Work location is ready to seed; job grade is not, because IDC's production records say
    # 5/C4/D3/D4, their TalentLink export says A/M/M1/P/S Band and their published framework says
    # E/M2/M1/M/P/A — and seeding the first as active would quietly make "which scheme governs"
    # look answered. Department is a third case: a Department entity already owns that concept and
    # carries the hrManagerId that routes requisition approvals, so a second source here would be
    # worse than the free text this register set out to fix.
    #
    # Without this flag the only available run seeds all of them together.
    known = set(EXISTING_FIELDS) | set(EXPORT_SOURCES)
    selected = set(args.list) if args.list else set(known)
    unknown = selected - known
    if unknown:
        parser.error(f"unknown list(s): {', '.join(sorted(unknown))}. "
                     f"Known: {', '.join(sorted(known))}")

    print(f"tenant={TENANT_ID}  table={TABLE_NAME}  profile={PROFILE}  region={REGION}\n")

    planned = []  # (list_type, value, order, active, source, label)

    if args.from_existing:
        existing = harvest_existing(selected)
        warn_near_duplicates(existing)
        for list_type, counts in existing.items():
            # Most-used first: a recruiter's commonest grade should not be last in the dropdown.
            for order, (value, n) in enumerate(counts.most_common(), start=1):
                planned.append((list_type, value, order, True,
                                f"existing tenant data ({n} records)", None))

    if args.from_idc_export:
        if TENANT_ID != "idc":
            print(f"  note: --from-idc-export on tenant '{TENANT_ID}', which is not idc.\n")
        already = {(lt, v) for lt, v, *_ in planned}
        for list_type, values in from_export(selected).items():
            for order, value in enumerate(values, start=100):
                if (list_type, value) in already:
                    continue
                # Retired on arrival: these are IDC's real values, and which set governs is a
                # question for IDC, not something a seed script should answer by switching them on.
                planned.append((list_type, value, order, False,
                                "TalentLink export 2026-12-18", None))

    if args.from_idc_offices:
        if "WORK_LOCATION" not in selected:
            parser.error("--from-idc-offices only fills WORK_LOCATION; "
                         "drop --list or include WORK_LOCATION")
        if TENANT_ID != "idc":
            print(f"  note: --from-idc-offices on tenant '{TENANT_ID}', which is not idc.\n")
        already = {(lt, v) for lt, v, *_ in planned}
        # Alphabetical, starting at 1: twenty-four towns across nine provinces are found by
        # spelling, not by how often anyone has used them. Reorder in the admin screen if a
        # different order turns out to read better.
        for order, (value, label) in enumerate(from_offices(), start=1):
            if ("WORK_LOCATION", value) in already:
                continue
            planned.append(("WORK_LOCATION", value, order, True,
                            "IDC office footprint 2027-01-02", label))

    tally = Counter()
    for list_type, value, order, active, source, label in planned:
        outcome = ("dry-run" if args.dry_run
                   else put(item_for(list_type, value, order, active, source, label)))
        tally[outcome] += 1
        state = "active " if active else "retired"
        print(f"  {outcome:<8} {state} {list_type:<17} {value}")

    print("\n" + ", ".join(f"{k}={v}" for k, v in tally.items()))
    print(f"{sum(1 for p in planned if p[3])} active, {sum(1 for p in planned if not p[3])} retired")
    if tally["failed"]:
        sys.exit(1)


if __name__ == "__main__":
    main()
