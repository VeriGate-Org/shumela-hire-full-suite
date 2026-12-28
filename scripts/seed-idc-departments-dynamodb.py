#!/usr/bin/env python3
"""
Seed IDC's 17 divisions as Department records, from the extracted reference dataset.

Register #138. Of everything in `scripts/data/idc-reference-data.json`, the divisions are the only
set with a real home: `Department` is an entity with its own table keys and uniqueness index.
Job grades, contract types, EEA occupational levels, locations and the workflow vocabularies are
free-text strings on Application/JobAd/JobProfile today — there is no lookup table to seed them
into, and inventing one here would be building a feature nobody asked for under cover of a seed
script. They stay in the JSON, available and explicit.

Idempotent in the house style: deterministic ids from a hash of the name, and a conditional put
that leaves an existing record alone rather than overwriting whatever IDC has since edited.

Usage:
  TENANT_ID=idc AWS_PROFILE=alusa-dev DYNAMODB_TABLE_NAME=shumelahire-dev-data \\
    python3 scripts/seed-idc-departments-dynamodb.py [--dry-run]

Defaults to --dry-run OFF but to the *dev* table: writing IDC's production tenant should be a
thing somebody types out in full.
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import uuid
from datetime import datetime, timezone

TENANT_ID = os.environ.get("TENANT_ID", "idc")
REGION = os.environ.get("AWS_REGION", "af-south-1")
TABLE_NAME = os.environ.get("DYNAMODB_TABLE_NAME", "shumelahire-dev-data")
PROFILE = os.environ.get("AWS_PROFILE", "alusa-dev")

DATASET = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "data", "idc-reference-data.json")

now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")


def department_id(name):
    """Stable across runs, so re-seeding cannot create a second copy of a division."""
    seed = f"{TENANT_ID}:DEPARTMENT:{name}"
    return str(uuid.UUID(hashlib.sha256(seed.encode()).hexdigest()[:32]))


def initials(name):
    skip = {"and", "of", "the", "for"}
    words = [w for w in name.replace("/", " ").replace(",", " ").split() if w.lower() not in skip]
    return "".join(w[0] for w in words).upper()[:6] or name[:6].upper()


def codes_for(names):
    """
    A short code per division, from the initials of its significant words — guaranteed distinct.

    IDC's export carries no department code and the entity has the field, so deriving one beats
    leaving it null: it is what the UI shows in tight columns. But initials collide, and the dry
    run proved it — "ISA/PICC" and "Industry Planning" both reduce to IP. Two divisions sharing a
    code is worse than no code at all, so a collision falls back to more of the name until the set
    is unique.

    Derived, not authoritative. IDC should be free to overwrite these, which is exactly why the
    conditional put below never touches an existing record.
    """
    assigned = {}
    taken = set()
    for name in sorted(names):
        candidate = initials(name)
        if candidate in taken:
            # Letters from the first word, then the first word plus the next initial, then a
            # numeric suffix — anything rather than a duplicate.
            compact = "".join(ch for ch in name if ch.isalnum()).upper()
            for attempt in [compact[:4], compact[:5], compact[:6]]:
                if attempt and attempt not in taken:
                    candidate = attempt
                    break
            else:
                suffix = 2
                while f"{candidate}{suffix}" in taken:
                    suffix += 1
                candidate = f"{candidate}{suffix}"
        taken.add(candidate)
        assigned[name] = candidate
    return assigned


def item_for(name, count, code):
    dept_id = department_id(name)
    return {
        "PK": {"S": f"TENANT#{TENANT_ID}"},
        "SK": {"S": f"DEPARTMENT#{dept_id}"},
        "GSI1PK": {"S": f"DEPT_ACTIVE#{TENANT_ID}#true"},
        "GSI1SK": {"S": f"DEPARTMENT#{name}"},
        "GSI4PK": {"S": f"DEPT_NAME#{TENANT_ID}#{name}"},
        "GSI4SK": {"S": f"DEPARTMENT#{dept_id}"},
        "id": {"S": dept_id},
        "tenantId": {"S": TENANT_ID},
        "name": {"S": name},
        "code": {"S": code},
        "description": {"S": f"IDC division — {count} requisitions in the TalentLink export of 18 Dec 2026"},
        "isActive": {"BOOL": True},
        "createdAt": {"S": now_iso},
        "updatedAt": {"S": now_iso},
    }


def put(item):
    result = subprocess.run(
        ["aws", "dynamodb", "put-item",
         "--table-name", TABLE_NAME,
         "--region", REGION,
         "--profile", PROFILE,
         "--condition-expression", "attribute_not_exists(PK)",
         "--item", json.dumps(item)],
        capture_output=True, text=True)
    if result.returncode == 0:
        return "created"
    if "ConditionalCheckFailedException" in result.stderr:
        return "exists"
    return f"failed: {result.stderr.strip().splitlines()[-1] if result.stderr.strip() else 'unknown'}"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true",
                        help="print what would be written and touch nothing")
    args = parser.parse_args()

    if not os.path.exists(DATASET):
        sys.exit(f"{DATASET} not found — run scripts/extract-idc-reference-data.py first.")

    with open(DATASET) as fh:
        divisions = json.load(fh)["organisation"]["divisions"]["values"]

    print(f"tenant={TENANT_ID}  table={TABLE_NAME}  profile={PROFILE}  region={REGION}")
    print(f"{len(divisions)} divisions from {DATASET}\n")

    codes = codes_for([d["value"] for d in divisions])

    tally = {"created": 0, "exists": 0, "failed": 0, "dry-run": 0}
    for entry in sorted(divisions, key=lambda d: d["value"]):
        name, count = entry["value"], entry["count"]
        item = item_for(name, count, codes[name])
        outcome = "dry-run" if args.dry_run else put(item)
        key = outcome if outcome in tally else "failed"
        tally[key] += 1
        print(f"  {outcome:<10} {item['code']['S']:<7} {name}"
              + (f"   [{outcome}]" if key == "failed" else ""))

    print("\n" + ", ".join(f"{k}={v}" for k, v in tally.items() if v))
    if tally["failed"]:
        sys.exit(1)


if __name__ == "__main__":
    main()
