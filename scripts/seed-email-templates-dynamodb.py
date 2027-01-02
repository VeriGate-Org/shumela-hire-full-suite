#!/usr/bin/env python3
"""
Seed a tenant's email templates — register #141's PR B.

Each of the 22 EmailTemplateKind values gets one active v1 row, built from this repo's own
classpath defaults (backend/src/main/resources/email-templates/*.json, added in PR A3) — the
exact same content EmailTemplate.defaultFor(kind) renders in-memory today if nothing is seeded,
made real and admin-editable instead of an unsaved fallback nobody can open an editor on.

There is no "seed every tenant" mode, on purpose — the same deliberate choice register #139's
reference-list seeder makes. Run once per tenant (idc, uthukela, test, and any future one) per
environment; an operator names the tenant, watches the output, and nothing happens to a tenant
nobody asked to seed.

Defaults to a dry run — prints what it would write without touching DynamoDB. Pass --apply to
actually write. A conditional put (attribute_not_exists(PK)) makes a real run idempotent: a kind
that already has a row — whether this script wrote it on an earlier run or an admin has since
edited it in the admin screen — is left exactly alone, never overwritten.

Prerequisites:
  - AWS credentials for the target account
  - The DynamoDB table must exist
  - backend/src/main/resources/email-templates/*.json must exist (PR A3)

Usage:
  AWS_PROFILE=alusa-dev DYNAMODB_TABLE_NAME=shumelahire-dev-data TENANT_ID=idc \\
    python3 scripts/seed-email-templates-dynamodb.py [--kind KIND] [--apply]

--kind seeds one kind and leaves the rest alone; repeatable. Omit it to seed all 22 at once, which
is the normal case — unlike register #139's reference lists, none of these 22 kinds carries an
open question about which of several real sources should govern; they are a straight transcription
of copy that already ships today, just moved out of Java source.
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

TEMPLATES_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                             "..", "backend", "src", "main", "resources", "email-templates")

# Must match EmailTemplateKind.java exactly — hardcoded here rather than parsed from the Java
# source, the same convention every other seed script in this directory follows for its own
# known list.
KINDS = [
    "APPLICATION_SUBMITTED", "APPLICATION_STATUS_CHANGED", "APPLICATION_WITHDRAWN",
    "APPLICATION_SHORTLISTED", "APPLICATION_REJECTED", "CONSENT_FORM_SENT",
    "INTERVIEW_SCHEDULED", "INTERVIEW_RESCHEDULED", "INTERVIEW_CANCELLED",
    "INTERVIEW_COMPLETED", "INTERVIEW_POSTPONED", "INTERVIEW_NO_SHOW",
    "OFFER_EXTENDED", "OFFER_WITHDRAWN", "TALENT_POOL_RETENTION_EXPIRING",
    "SHORTLIST_APPROVAL_REQUIRED", "SHORTLIST_APPROVAL_APPROVED", "SHORTLIST_APPROVAL_REJECTED",
    "REFERENCE_CHECK_REQUEST", "REFERENCE_CHECK_REMINDER", "SCHEDULED_REPORT_READY",
    "AGENCY_SOURCING_REQUEST",
]

now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")


def resource_file_for(kind):
    """Mirrors EmailTemplate.resourceFileFor(kind) exactly — same filename, same tenant-agnostic
    default content this script is making real."""
    return kind.lower().replace("_", "-") + ".json"


def load_default_clauses(kind):
    path = os.path.join(TEMPLATES_DIR, resource_file_for(kind))
    if not os.path.exists(path):
        sys.exit(f"Missing default template resource for {kind}: {path}")
    with open(path) as fh:
        return json.load(fh)


def template_id(kind):
    """Deterministic per tenant+kind, so a re-run targets the same row instead of creating a
    duplicate the conditional put would then have to reject."""
    seed = f"{TENANT_ID}:EMAILTEMPLATE:{kind}"
    return str(uuid.UUID(hashlib.sha256(seed.encode()).hexdigest()[:32]))


def item_for(kind):
    tid = template_id(kind)
    clauses = load_default_clauses(kind)
    return {
        "PK": {"S": f"TENANT#{TENANT_ID}"},
        "SK": {"S": f"EMAILTEMPLATE#{tid}"},
        "GSI1PK": {"S": f"EMAILTEMPLATE_KIND#{kind}"},
        "GSI1SK": {"S": f"EMAILTEMPLATE#{now_iso}"},
        "id": {"S": tid},
        "tenantId": {"S": TENANT_ID},
        "kind": {"S": kind},
        "versionNumber": {"N": "1"},
        "isActive": {"BOOL": True},
        "clausesJson": {"S": json.dumps(clauses)},
        "createdBy": {"S": "seed-script"},
        "createdAt": {"S": now_iso},
    }


def aws(args):
    return subprocess.run(["aws"] + args + ["--region", REGION, "--profile", PROFILE],
                          capture_output=True, text=True)


def put(item):
    result = aws(["dynamodb", "put-item", "--table-name", TABLE_NAME,
                  "--condition-expression", "attribute_not_exists(PK)",
                  "--item", json.dumps(item)])
    if result.returncode == 0:
        return "created"
    if "ConditionalCheckFailedException" in result.stderr:
        # Already there, left exactly as it is — whether this script wrote it on an earlier run
        # or an admin has since edited it. Never overwritten.
        return "exists"
    last_line = result.stderr.strip().splitlines()[-1] if result.stderr.strip() else "unknown error"
    return f"failed ({last_line})"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--kind", action="append", metavar="KIND",
                        help="seed only this kind; repeatable. Default: all 22")
    parser.add_argument("--apply", action="store_true",
                        help="actually write to DynamoDB — omit for a dry run")
    args = parser.parse_args()

    selected = args.kind if args.kind else list(KINDS)
    unknown = set(selected) - set(KINDS)
    if unknown:
        parser.error(f"unknown kind(s): {', '.join(sorted(unknown))}. Known: {', '.join(KINDS)}")

    print(f"tenant={TENANT_ID}  table={TABLE_NAME}  profile={PROFILE}  region={REGION}"
          f"  mode={'apply' if args.apply else 'dry-run'}\n")

    tally = Counter()
    for kind in selected:
        # Always build the real item — a dry run that skipped this would never notice a missing
        # or malformed classpath resource, which is exactly the kind of mistake a dry run exists
        # to catch before anything is written for real.
        item = item_for(kind)
        clause_count = len(json.loads(item["clausesJson"]["S"]))
        if args.apply:
            outcome = put(item)
        else:
            outcome = f"dry-run ({clause_count} clauses)"
        tally[outcome.split(" ")[0]] += 1
        print(f"  {outcome:<24} {kind}")

    print("\n" + ", ".join(f"{k}={v}" for k, v in tally.items()))
    if any(k.startswith("failed") for k in tally):
        sys.exit(1)
    if not args.apply:
        print("\nDry run only — nothing was written. Re-run with --apply to seed for real.")


if __name__ == "__main__":
    main()
