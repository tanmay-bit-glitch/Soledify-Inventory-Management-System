"""Create a short-lived access token for the local warehouse development profile."""

import argparse
import base64
import hashlib
import hmac
import json
import os
import time
from pathlib import Path


def settings():
    env_file = Path(__file__).resolve().parents[1] / ".env"
    values = {}
    if env_file.exists():
        for line in env_file.read_text().splitlines():
            name, separator, value = line.partition("=")
            if separator and name.strip() and not name.lstrip().startswith("#"):
                values[name.strip()] = value.strip()
    return values | os.environ


def token(key, *, subject, audience, permissions, warehouse_ids=(), project_ids=(), expires_in=3600):
    def encode(value):
        return base64.urlsafe_b64encode(value).decode().rstrip("=")

    now = int(time.time())
    header = encode(b'{"alg":"HS256","typ":"JWT"}')
    claims = encode(json.dumps({
        "iss": "soledify-development",
        "sub": subject,
        "aud": [audience],
        "iat": now,
        "exp": now + expires_in,
        "permissions": permissions,
        "warehouse_ids": warehouse_ids,
        "project_ids": project_ids,
    }, separators=(",", ":")).encode())
    message = f"{header}.{claims}"
    signature = hmac.new(key.encode(), message.encode(), hashlib.sha256).digest()
    return f"{message}.{encode(signature)}"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--subject", default="dev-warehouse-manager")
    parser.add_argument("--read-only", action="store_true")
    parser.add_argument("--warehouse-id", type=int, action="append", default=[])
    parser.add_argument("--project-id", type=int, action="append", default=[])
    parser.add_argument("--projects-only", action="store_true")
    args = parser.parse_args()
    config = settings()
    signing_key = config.get("WAREHOUSE_DEV_SIGNING_KEY", "")
    if len(signing_key.encode()) < 32:
        parser.error("Set WAREHOUSE_DEV_SIGNING_KEY to at least 32 bytes in .env or the environment.")
    granted = ["warehouse.read"] if args.read_only else ["warehouse.read", "warehouse.manage"]
    granted.extend(["project.read", "recommendations.read"])
    if not args.read_only:
        granted.extend(["project.manage", "bom.manage", "reservation.create", "reservation.release", "dispatch.manage", "recommendations.approve"])
    if not args.project_id and not args.warehouse_id:
        granted.append("project.all")
    if not args.warehouse_id and not args.project_id:
        granted.append("warehouse.all")
    if not args.read_only:
        granted.extend(["transfer.create", "transfer.approve", "transfer.dispatch", "transfer.receive"])
    if args.projects_only:
        granted = [permission for permission in granted if permission.startswith(("project.", "recommendations.")) or permission in ("bom.manage", "reservation.create", "reservation.release", "dispatch.manage")]
    print(token(signing_key, subject=args.subject, audience=config.get("JWT_AUDIENCE", "soledify-warehouse"),
                permissions=granted, warehouse_ids=args.warehouse_id, project_ids=args.project_id))
