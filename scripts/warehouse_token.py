
"""Create short-lived access tokens for local Soledify development."""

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


def token(key, *, subject, audience, permissions,
          warehouse_ids=(), project_ids=(), expires_in=3600, extra_claims=None):
    def encode(value):
        return base64.urlsafe_b64encode(value).decode().rstrip("=")

    now = int(time.time())
    header = encode(b'{"alg":"HS256","typ":"JWT"}')
    payload = {
        "iss": "soledify-development",
        "sub": subject,
        "aud": [audience],
        "iat": now,
        "exp": now + expires_in,
        "permissions": permissions,
        "warehouse_ids": warehouse_ids,
        "project_ids": project_ids,
    }
    if extra_claims:
        payload.update(extra_claims)
    claims = encode(json.dumps(payload, separators=(",", ":")).encode())

    message = f"{header}.{claims}"
    signature = hmac.new(
        key.encode(), message.encode(), hashlib.sha256
    ).digest()

    return f"{message}.{encode(signature)}"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--subject", default="dev-warehouse-manager")
    parser.add_argument("--read-only", action="store_true")
    parser.add_argument("--warehouse-id", type=int, action="append", default=[])
    parser.add_argument("--project-id", type=int, action="append", default=[])
    parser.add_argument("--projects-only", action="store_true")
    parser.add_argument("--suppliers-only", action="store_true")
    parser.add_argument("--supplier-portal-id", type=int, default=None)
    parser.add_argument("--customer-portal-id", type=int, default=None)
    args = parser.parse_args()

    config = settings()
    signing_key = config.get("WAREHOUSE_DEV_SIGNING_KEY", "")

    if len(signing_key.encode()) < 32:
        parser.error(
            "Set WAREHOUSE_DEV_SIGNING_KEY to at least 32 bytes."
        )

    extra_claims = {}
    if args.supplier_portal_id is not None:
        granted = ["portal.supplier"]
        extra_claims["supplier_id"] = args.supplier_portal_id
    elif args.customer_portal_id is not None:
        granted = ["portal.customer"]
        extra_claims["customer_id"] = args.customer_portal_id
    elif args.suppliers_only:
        granted = (
            ["supplier.read"]
            if args.read_only
            else ["supplier.read", "supplier.manage"]
        )
    else:
        granted = (
            ["warehouse.read"]
            if args.read_only
            else ["warehouse.read", "warehouse.manage"]
        )

        granted.extend([
            "project.read", "recommendations.read",
            "supplier.read", "purchase_order.read",
            "grn.read", "customer.read",
            "quotation.read", "sales_order.read",
            "analytics.read"
        ])

        if not args.read_only:
            granted.extend([
                "project.manage", "bom.manage",
                "reservation.create", "reservation.release",
                "dispatch.manage", "recommendations.approve",
                "supplier.manage",
                "purchase_order.manage", "purchase_order.approve",
                "grn.manage",
                "customer.manage",
                "quotation.manage",
                "sales_order.manage",
                "analytics.manage",
                "portal.supplier", "portal.customer"
            ])

        if not args.project_id and not args.warehouse_id:
            granted.append("project.all")

        if not args.warehouse_id and not args.project_id:
            granted.append("warehouse.all")

        if not args.read_only:
            granted.extend([
                "transfer.create", "transfer.approve",
                "transfer.dispatch", "transfer.receive"
            ])

        if args.projects_only:
            granted = [
                permission for permission in granted
                if permission.startswith(
                    ("project.", "recommendations.")
                ) or permission in (
                    "bom.manage", "reservation.create",
                    "reservation.release", "dispatch.manage"
                )
            ]

    print(token(
        signing_key,
        subject=args.subject,
        audience=config.get("JWT_AUDIENCE", "soledify-warehouse"),
        permissions=granted,
        warehouse_ids=args.warehouse_id,
        project_ids=args.project_id,
        extra_claims=extra_claims
    ))
