#!/usr/bin/env python3
"""
Retire a reference value, or reinstate one, without the admin screen.

Register #140. The screen that normally does this (/admin/reference-lists) and the API behind it
both landed after v2.35.0, so neither is in production yet — and the values seeded on 2 Jan 2027
need correcting before the release that will first show them in a picker. This is the stopgap for
that window.

Prefer the admin screen once it is released. Going through the API means the change is attributed
and written to the audit log; this script writes straight to DynamoDB and therefore is not audited,
which is the same limitation the seeding run carried and the reason this is a stopgap rather than a
tool.

Retiring is not deleting, here as everywhere: the row stays, isActive goes false, and every record
already holding the value keeps it. ReferenceSelect offers such a value marked "not in the list",
so retiring cannot blank a field on a record that already has one.

Usage:
  AWS_PROFILE=alusa-dev DYNAMODB_TABLE_NAME=shumelahire-data TENANT_ID=idc \\
    python3 scripts/retire-reference-value.py WORK_LOCATION "IDC Snadtom" [--reinstate] [--dry-run]

Values are matched exactly, including case and spacing, because that is how they are stored and
keyed. The id is derived the same way the seeder derives it, so no lookup is needed — but the
update is conditional on the row existing, so a value that was never seeded fails loudly instead of
creating a half-formed row.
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

LIST_TYPES = ("JOB_GRADE", "DEPARTMENT", "WORK_LOCATION", "CONTRACT_TYPE", "SOURCING_CHANNEL")


def aws(args):
    return subprocess.run(["aws"] + args + ["--region", REGION, "--profile", PROFILE],
                          capture_output=True, text=True)


def value_id(list_type, value):
    """The same derivation the seeder uses, so the row is addressable without a scan."""
    seed = f"{TENANT_ID}:REFERENCE_VALUE:{list_type}:{value}"
    return str(uuid.UUID(hashlib.sha256(seed.encode()).hexdigest()[:32]))


def read(rv_id):
    result = aws(["dynamodb", "get-item", "--table-name", TABLE_NAME,
                  "--key", json.dumps({"PK": {"S": f"TENANT#{TENANT_ID}"},
                                       "SK": {"S": f"REFERENCE_VALUE#{rv_id}"}}),
                  "--output", "json"])
    if result.returncode != 0:
        sys.exit(f"Could not read {rv_id}:\n{result.stderr.strip()}")
    return json.loads(result.stdout or "{}").get("Item")


def set_active(rv_id, active, now_iso):
    # Conditional on the row existing: update-item would otherwise happily create one, and a
    # reference value with nothing but a key and isActive is worse than a clear failure.
    return aws(["dynamodb", "update-item", "--table-name", TABLE_NAME,
                "--key", json.dumps({"PK": {"S": f"TENANT#{TENANT_ID}"},
                                     "SK": {"S": f"REFERENCE_VALUE#{rv_id}"}}),
                "--update-expression", "SET isActive = :a, updatedAt = :u",
                "--condition-expression", "attribute_exists(PK)",
                "--expression-attribute-values", json.dumps({
                    ":a": {"BOOL": active}, ":u": {"S": now_iso}}),
                "--return-values", "ALL_NEW", "--output", "json"])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("list_type", choices=LIST_TYPES)
    parser.add_argument("values", nargs="+", help="exact stored values")
    parser.add_argument("--reinstate", action="store_true",
                        help="set active instead of retiring")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    active = bool(args.reinstate)
    verb = "reinstate" if active else "retire"
    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")

    print(f"tenant={TENANT_ID}  table={TABLE_NAME}  list={args.list_type}  action={verb}\n")

    planned = []
    missing = []
    for value in args.values:
        rv_id = value_id(args.list_type, value)
        item = read(rv_id)
        if not item:
            missing.append(value)
            print(f"  MISSING  {value!r}  (no such value in {args.list_type})")
            continue
        was = item.get("isActive", {}).get("BOOL")
        stored = item.get("value", {}).get("S")
        # Reported rather than skipped: a no-op is a useful thing to know, and silently doing
        # nothing is how somebody concludes the change did not work.
        state = "already " + ("active" if active else "retired") if was == active else \
                ("active" if was else "retired") + f" → {'active' if active else 'retired'}"
        print(f"  {'would ' + verb if args.dry_run else verb:<10} {stored!r:<22} {state}")
        if was != active:
            planned.append((rv_id, stored))

    if missing:
        sys.exit(f"\nRefusing to continue: {len(missing)} value(s) not found. "
                 f"Check spelling and case — values are stored and keyed exactly as given.")

    if not planned:
        print("\nNothing to change.")
        return

    if args.dry_run:
        print(f"\ndry run: {len(planned)} would change")
        return

    failed = 0
    for rv_id, stored in planned:
        result = set_active(rv_id, active, now_iso)
        if result.returncode != 0:
            failed += 1
            print(f"  FAILED   {stored!r}: {result.stderr.strip()}")
            continue
        now = json.loads(result.stdout)["Attributes"].get("isActive", {}).get("BOOL")
        # Read back from the write's own return value, not a second request: this is the state the
        # table accepted, which is the only claim worth printing.
        print(f"  done     {stored!r} isActive={now}")

    print(f"\n{len(planned) - failed} changed, {failed} failed")
    if failed:
        sys.exit(1)


if __name__ == "__main__":
    main()
