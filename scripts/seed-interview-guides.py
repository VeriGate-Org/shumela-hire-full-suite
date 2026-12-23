#!/usr/bin/env python3
"""
Seed the interview-guide document library from IDC's real templates.

Uploads through the live API rather than writing S3 + DynamoDB directly, so the documents land
exactly where the running application would put them — same bucket resolution, same storage key
convention, same DynamoDB shape, same audit-log entry. Writing the two stores by hand would have
to reimplement all of that and would silently drift the moment any of it changed.

Usage:
    python3 scripts/seed-interview-guides.py --env dev
    python3 scripts/seed-interview-guides.py --env prod

Auth: needs a Cognito user in one of ADMIN / HR_MANAGER / RECRUITER / HR_ADMINISTRATOR.
Pass --username/--password, or set SEED_USERNAME / SEED_PASSWORD.

Idempotent: an interview guide whose title already exists in the target tenant's library is
skipped rather than uploaded again, so a re-run after a partial failure does not create duplicates.
"""

import argparse
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

TEMPLATES = Path.home() / "Documents/01 arthmatic/02 - projects/idc - talent response/Talent Acquisition Templates"

GUIDES = [
    {
        "file": "HR Interview Guide.doc",
        "title": "HR Interview Guide",
        "description": "IDC's standard HR panel interview guide.",
    },
    {
        "file": "Line Manager Interview Guide.doc",
        "title": "Line Manager Interview Guide",
        "description": "IDC's standard line-manager interview guide.",
    },
]

ENVIRONMENTS = {
    "dev": {
        "api": "https://alx7ytlp6b.execute-api.af-south-1.amazonaws.com",
        "pool": "af-south-1_fbnfVdGsI",
        "client": "6f4pjvsbt4h07bnosfes18hr6j",
        "tenant": "default",
    },
    "prod": {
        "api": "https://bde00npw36.execute-api.af-south-1.amazonaws.com",
        "pool": "af-south-1_P5xpdGVds",
        "client": None,  # resolved from the deployed Lambda, see client_id()
        "tenant": "idc",
    },
}

AWS_PROFILE = "alusa-dev"
AWS_REGION = "af-south-1"
DOC_CONTENT_TYPE = "application/msword"


def aws(*args):
    result = subprocess.run(
        ["aws", *args, "--profile", AWS_PROFILE, "--region", AWS_REGION],
        capture_output=True, text=True,
    )
    if result.returncode != 0:
        raise SystemExit(f"aws {' '.join(args[:2])} failed: {result.stderr.strip()[:300]}")
    return result.stdout


def client_id(env):
    configured = ENVIRONMENTS[env]["client"]
    if configured:
        return configured
    functions = json.loads(aws("lambda", "list-functions", "--output", "json"))["Functions"]
    prefix = "shumelahire-serverless-ApiFunction" if env == "prod" else "shumelahire-dev-serverless-ApiFunction"
    for fn in functions:
        if fn["FunctionName"].startswith(prefix):
            config = json.loads(aws("lambda", "get-function-configuration",
                                    "--function-name", fn["FunctionName"], "--output", "json"))
            return config["Environment"]["Variables"]["COGNITO_CLIENT_ID"]
    raise SystemExit(f"could not resolve the Cognito client id for {env}")


def id_token(env, username, password):
    out = aws("cognito-idp", "initiate-auth",
              "--client-id", client_id(env),
              "--auth-flow", "USER_PASSWORD_AUTH",
              "--auth-parameters", f"USERNAME={username},PASSWORD={password}",
              "--query", "AuthenticationResult.IdToken", "--output", "text")
    token = out.strip()
    if not token or token == "None":
        raise SystemExit("authentication returned no ID token")
    return token


def existing_titles(env, token):
    cfg = ENVIRONMENTS[env]
    request = urllib.request.Request(
        f"{cfg['api']}/api/document-library?category=INTERVIEW_GUIDE",
        headers={"Authorization": f"Bearer {token}", "X-Tenant-Id": cfg["tenant"]},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        return {item["title"] for item in json.load(response)}


def multipart_body(fields, filename, file_bytes):
    """Encode exactly as a browser does: text parts carry no Content-Type of their own."""
    boundary = f"----seed{uuid.uuid4().hex}"
    out = bytearray()
    for name, value in fields.items():
        out += f"--{boundary}\r\n".encode()
        out += f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode()
        out += f"{value}\r\n".encode()
    out += f"--{boundary}\r\n".encode()
    out += f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'.encode()
    out += f"Content-Type: {DOC_CONTENT_TYPE}\r\n\r\n".encode()
    out += file_bytes + b"\r\n"
    out += f"--{boundary}--\r\n".encode()
    return bytes(out), boundary


def upload(env, token, guide):
    cfg = ENVIRONMENTS[env]
    source = TEMPLATES / guide["file"]
    if not source.is_file():
        raise SystemExit(f"template not found: {source}")

    body, boundary = multipart_body(
        {"title": guide["title"], "description": guide["description"], "category": "INTERVIEW_GUIDE"},
        guide["file"], source.read_bytes(),
    )
    request = urllib.request.Request(
        f"{cfg['api']}/api/document-library", data=body, method="POST",
        headers={
            "Authorization": f"Bearer {token}",
            "X-Tenant-Id": cfg["tenant"],
            "Content-Type": f"multipart/form-data; boundary={boundary}",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            return json.load(response)
    except urllib.error.HTTPError as e:
        raise SystemExit(f"upload of {guide['title']} failed: HTTP {e.code} {e.read().decode()[:300]}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--env", choices=sorted(ENVIRONMENTS), required=True)
    parser.add_argument("--username", default=os.environ.get("SEED_USERNAME"))
    parser.add_argument("--password", default=os.environ.get("SEED_PASSWORD"))
    parser.add_argument("--dry-run", action="store_true",
                        help="list what would be uploaded, touching nothing")
    args = parser.parse_args()

    cfg = ENVIRONMENTS[args.env]
    print(f"Target: {args.env} — tenant '{cfg['tenant']}' at {cfg['api']}")

    if args.dry_run:
        for guide in GUIDES:
            source = TEMPLATES / guide["file"]
            state = "found" if source.is_file() else "MISSING"
            print(f"  would upload {guide['title']:<32} ({state}, {source})")
        return

    if not args.username or not args.password:
        raise SystemExit("need --username/--password (or SEED_USERNAME/SEED_PASSWORD)")

    token = id_token(args.env, args.username, args.password)
    already = existing_titles(args.env, token)
    print(f"Library currently holds {len(already)} interview guide(s).")

    for guide in GUIDES:
        if guide["title"] in already:
            print(f"  = {guide['title']} — already present, skipped")
            continue
        saved = upload(args.env, token, guide)
        print(f"  + {guide['title']} — uploaded as {saved['id']} ({saved['storageKey']})")

    print("Done.")


if __name__ == "__main__":
    main()
