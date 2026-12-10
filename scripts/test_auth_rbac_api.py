"""End-to-end authentication, refresh-rotation, Option A revocation, and RBAC API tests.

Designed to run against an isolated V12-migrated database (such as soledify_auth_test on port 3307)
with AUTH_JWT_SIGNING_KEY configured, cleaning up its own uniquely prefixed test records.
"""

import concurrent.futures
import http.cookiejar
import json
import os
import subprocess
import threading
import unittest
import urllib.error
import urllib.request
import uuid

from test_warehouse_api import CONFIG, ORIGIN
from warehouse_token import token as mint_dev_token

MYSQL_EXE = os.getenv("SOLEDIFY_MYSQL_CLI", r"C:\Program Files\MySQL\MySQL Server 26.10\bin\mysql.exe")
DB_PORT = os.getenv("SOLEDIFY_TEST_AUTH_DB_PORT", "3307")
DB_NAME = os.getenv("SOLEDIFY_TEST_AUTH_DB_NAME", "soledify_auth_test")
DB_USER = os.getenv("SOLEDIFY_TEST_AUTH_DB_USER", CONFIG.get("DB_USER", "soledify"))
DB_PASS = os.getenv("SOLEDIFY_TEST_AUTH_DB_PASSWORD", CONFIG.get("DB_PASSWORD", ""))


def mysql_exec(sql):
    if DB_PORT == "3306" or DB_NAME == "soledify":
        raise RuntimeError("Refusing to run auth integration SQL against port 3306 or main soledify database.")
    env = os.environ.copy()
    env["MYSQL_PWD"] = DB_PASS
    result = subprocess.run(
        [MYSQL_EXE, "-h", "127.0.0.1", "-P", str(DB_PORT), "-u", DB_USER, "-D", DB_NAME, "-N", "-e", sql],
        env=env, capture_output=True, text=True, check=True)
    return result.stdout.strip()


def http_call(method, path, body=None, bearer=None, headers=None, opener=None):
    hdrs = dict(headers or {})
    if bearer:
        hdrs["Authorization"] = f"Bearer {bearer}"
    if body is not None:
        hdrs["Content-Type"] = "application/json"
    req = urllib.request.Request(
        ORIGIN + path,
        method=method,
        headers=hdrs,
        data=json.dumps(body).encode() if body is not None else None,
    )
    client = opener or urllib.request.build_opener()
    try:
        resp = client.open(req, timeout=10)
    except urllib.error.HTTPError as err:
        resp = err
    with resp:
        raw = resp.read().decode()
        ct = resp.headers.get_content_type()
        parsed = json.loads(raw) if "json" in ct and raw else raw
        return resp.status, parsed, resp.headers


class AuthRbacApi(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.run_tag = uuid.uuid4().hex[:8]
        cls.admin_username = f"TEST_AUTH_ADMIN_{cls.run_tag}"
        cls.admin_password = f"AdminPass!{cls.run_tag}99"
        cls.created_perms = []
        cls.created_roles = []
        cls.created_users = []

        # Seed isolated permissions needed for admin RBAC tests if not yet in V13.
        for code, name, desc, mod in [
            ("users.read", "Read users", "View user accounts", "IDENTITY"),
            ("users.manage", "Manage users", "Manage user accounts", "IDENTITY"),
            ("roles.manage", "Manage roles", "Manage roles and permissions", "IDENTITY"),
        ]:
            exists = mysql_exec(f"SELECT COUNT(*) FROM permissions WHERE code='{code}';")
            if exists == "0":
                mysql_exec(f"INSERT INTO permissions (code, name, description, module) VALUES ('{code}', '{name}', '{desc}', '{mod}');")
                cls.created_perms.append(code)

        # Give SUPER_ADMIN the 3 admin perms + warehouse.read for testing (tracked for cleanup).
        cls.super_role_id = int(mysql_exec("SELECT id FROM roles WHERE code='SUPER_ADMIN';"))
        cls.added_super_perms = []
        for code in ["users.read", "users.manage", "roles.manage", "warehouse.read"]:
            pid = int(mysql_exec(f"SELECT id FROM permissions WHERE code='{code}';"))
            had = mysql_exec(f"SELECT COUNT(*) FROM role_permissions WHERE role_id={cls.super_role_id} AND permission_id={pid};")
            if had == "0":
                mysql_exec(f"INSERT INTO role_permissions (role_id, permission_id) VALUES ({cls.super_role_id}, {pid});")
                cls.added_super_perms.append(pid)

        # Ensure one isolated warehouse exists for scope tests.
        cls.test_wh_id = int(mysql_exec(
            "SELECT COALESCE((SELECT id FROM warehouses ORDER BY id LIMIT 1), 0);"
        ))
        cls.created_wh = False
        if cls.test_wh_id == 0:
            wh_code = f"TWH-{cls.run_tag.upper()}"
            mysql_exec(
                f"INSERT INTO warehouses (code, name, address, city, region, postal_code, country) "
                f"VALUES ('{wh_code}', 'Auth Test Depot', 'Test Rd', 'Pune', 'MH', '411001', 'India');"
            )
            cls.test_wh_id = int(mysql_exec(f"SELECT id FROM warehouses WHERE code='{wh_code}';"))
            cls.created_wh = True

        # Bootstrap or insert test SUPER_ADMIN using BCrypt via /api/users? No, insert directly with known BCrypt hash from Spring/Python?
        # Even cleaner: mint a short-lived dev token with users.manage & roles.manage to create our test SUPER_ADMIN via REST!
        dev_admin_token = mint_dev_token(
            CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
            subject="test-suite-bootstrap",
            audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
            permissions=["users.read", "users.manage", "roles.manage"],
        )
        status, created, _ = http_call(
            "POST", "/api/users",
            body={
                "username": cls.admin_username,
                "email": f"{cls.admin_username.lower()}@example.org",
                "displayName": "Test Auth Admin",
                "initialPassword": cls.admin_password,
                "mustChangePassword": False,
                "roleIds": [cls.super_role_id],
                "warehouseIds": [cls.test_wh_id],
                "projectIds": [],
            },
            bearer=dev_admin_token,
        )
        if status != 201:
            raise RuntimeError(f"Failed to seed test admin user: HTTP {status} {created!r}")
        cls.admin_user_id = created["id"]
        cls.created_users.append(cls.admin_user_id)

    @classmethod
    def tearDownClass(cls):
        if cls.created_users:
            ids = ",".join(str(i) for i in cls.created_users)
            mysql_exec(f"UPDATE refresh_tokens SET replaced_by_id = NULL WHERE user_id IN ({ids});")
            mysql_exec(f"DELETE FROM refresh_tokens WHERE user_id IN ({ids});")
            mysql_exec(f"DELETE FROM user_warehouse_scopes WHERE user_id IN ({ids});")
            mysql_exec(f"DELETE FROM user_project_scopes WHERE user_id IN ({ids});")
            mysql_exec(f"DELETE FROM user_roles WHERE user_id IN ({ids});")
            mysql_exec(f"DELETE FROM users WHERE id IN ({ids});")
        if cls.created_roles:
            rids = ",".join(str(i) for i in cls.created_roles)
            mysql_exec(f"DELETE FROM role_permissions WHERE role_id IN ({rids});")
            mysql_exec(f"DELETE FROM roles WHERE id IN ({rids});")
        if cls.added_super_perms:
            pids = ",".join(str(i) for i in cls.added_super_perms)
            mysql_exec(f"DELETE FROM role_permissions WHERE role_id={cls.super_role_id} AND permission_id IN ({pids});")
        if cls.created_perms:
            codes = ",".join(f"'{c}'" for c in cls.created_perms)
            mysql_exec(f"DELETE FROM permissions WHERE code IN ({codes});")
        if cls.created_wh:
            mysql_exec(f"DELETE FROM warehouses WHERE id={cls.test_wh_id};")

    def new_cookie_opener(self):
        jar = http.cookiejar.CookieJar()
        return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar)), jar

    def test_01_login_refresh_rotation_reuse_detection_and_logout(self):
        opener, jar = self.new_cookie_opener()
        status, body, hdrs = http_call(
            "POST", "/api/auth/login",
            body={"identifier": self.admin_username, "password": self.admin_password},
            opener=opener,
        )
        self.assertEqual(status, 200, body)
        self.assertEqual(body["tokenType"], "Bearer")
        self.assertEqual(body["expiresIn"], 900)
        self.assertEqual(body["user"]["source"], "local")
        self.assertIn("warehouse.read", body["user"]["permissions"])
        self.assertIn(self.test_wh_id, body["user"]["warehouseIds"])
        self.assertNotIn("passwordHash", json.dumps(body))

        cookie_header = hdrs.get("Set-Cookie", "")
        self.assertIn("HttpOnly", cookie_header)
        self.assertIn("Path=/api/auth", cookie_header)
        first_cookie = next(c.value for c in jar if c.name == "soledify_refresh")

        # Bad credentials & unknown user
        self.assertEqual(http_call("POST", "/api/auth/login", {"identifier": self.admin_username, "password": "wrong"})[0], 401)
        self.assertEqual(http_call("POST", "/api/auth/login", {"identifier": "no_such_user", "password": "wrong"})[0], 401)

        # /me & dev token coexistence
        me_status, me_body, _ = http_call("GET", "/api/auth/me", bearer=body["accessToken"])
        self.assertEqual(me_status, 200)
        self.assertEqual(me_body["source"], "local")

        dev_tok = mint_dev_token(
            CONFIG["WAREHOUSE_DEV_SIGNING_KEY"], subject="dev-tester",
            audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"), permissions=["warehouse.read", "warehouse.all"])
        self.assertEqual(http_call("GET", "/api/warehouses", bearer=dev_tok)[0], 200)
        self.assertEqual(http_call("GET", "/api/auth/me", bearer=dev_tok)[1]["source"], "development")

        # CSRF origin failure on /refresh
        self.assertEqual(http_call("POST", "/api/auth/refresh", headers={"Origin": "https://evil.example"}, opener=opener)[0], 403)
        self.assertEqual(http_call("POST", "/api/auth/refresh")[0], 403)

        # Valid refresh rotates token
        ref_status, ref_body, _ = http_call(
            "POST", "/api/auth/refresh",
            headers={"Origin": "http://127.0.0.1:5173", "X-Requested-With": "fetch"},
            opener=opener,
        )
        self.assertEqual(ref_status, 200, ref_body)
        second_cookie = next(c.value for c in jar if c.name == "soledify_refresh")
        self.assertNotEqual(first_cookie, second_cookie)

        # Replay first (rotated) cookie -> reuse detected -> 401 and family revoked!
        replay_status, _, _ = http_call(
            "POST", "/api/auth/refresh",
            headers={"Origin": "http://127.0.0.1:5173", "X-Requested-With": "fetch", "Cookie": f"soledify_refresh={first_cookie}"},
        )
        self.assertEqual(replay_status, 401)

        # Now even second_cookie in same family MUST fail with 401!
        after_reuse_status, _, _ = http_call(
            "POST", "/api/auth/refresh",
            headers={"Origin": "http://127.0.0.1:5173", "X-Requested-With": "fetch", "Cookie": f"soledify_refresh={second_cookie}"},
        )
        self.assertEqual(after_reuse_status, 401)

        # Logout and repeated logout safely return 204
        opener2, _ = self.new_cookie_opener()
        self.assertEqual(http_call("POST", "/api/auth/login", {"identifier": self.admin_username, "password": self.admin_password}, opener=opener2)[0], 200)
        self.assertEqual(http_call("POST", "/api/auth/logout", headers={"Origin": "http://127.0.0.1:5173"}, opener=opener2)[0], 204)
        self.assertEqual(http_call("POST", "/api/auth/logout", headers={"Origin": "http://127.0.0.1:5173"}, opener=opener2)[0], 204)
        self.assertEqual(http_call("POST", "/api/auth/refresh", headers={"Origin": "http://127.0.0.1:5173"}, opener=opener2)[0], 401)

    def test_02_immediate_invalidation_rbac_admin_and_scope_updates(self):
        admin_login = http_call("POST", "/api/auth/login", {"identifier": self.admin_username, "password": self.admin_password})[1]
        admin_jwt = admin_login["accessToken"]

        # Create custom role with warehouse.read only
        role_code = f"TEST_ROLE_{self.run_tag.upper()}"
        r_status, role, _ = http_call(
            "POST", "/api/roles",
            body={"code": role_code, "name": "Test Custom Reader", "description": "Audit test", "permissionCodes": ["warehouse.read"]},
            bearer=admin_jwt,
        )
        self.assertEqual(r_status, 201, role)
        self.created_roles.append(role["id"])

        # Create non-admin user with custom role & NO warehouse scopes initially
        user_name = f"TEST_AUTH_USER_{self.run_tag}"
        user_pass = f"UserPass!{self.run_tag}99"
        u_status, user, _ = http_call(
            "POST", "/api/users",
            body={
                "username": user_name,
                "email": f"{user_name.lower()}@example.org",
                "displayName": "Test Scoped User",
                "initialPassword": user_pass,
                "mustChangePassword": False,
                "roleIds": [role["id"]],
                "warehouseIds": [],
                "projectIds": [],
            },
            bearer=admin_jwt,
        )
        self.assertEqual(u_status, 201, user)
        self.created_users.append(user["id"])

        # Log in as non-admin user
        opener, _ = self.new_cookie_opener()
        u_login_status, u_login, _ = http_call("POST", "/api/auth/login", {"identifier": user_name, "password": user_pass}, opener=opener)
        self.assertEqual(u_login_status, 200, u_login)
        user_jwt = u_login["accessToken"]

        # Non-admin denied admin endpoints (403), sees 0 warehouses (empty scope)
        self.assertEqual(http_call("GET", "/api/users", bearer=user_jwt)[0], 403)
        self.assertEqual(http_call("GET", "/api/warehouses", bearer=user_jwt)[1]["total"], 0)

        # Admin assigns warehouse scope -> user_jwt IMMEDIATELY invalidated (401)
        s_status, updated_u, _ = http_call(
            "PUT", f"/api/users/{user['id']}/scopes",
            body={"warehouseIds": [self.test_wh_id], "projectIds": [], "version": user["version"]},
            bearer=admin_jwt,
        )
        self.assertEqual(s_status, 200, updated_u)
        self.assertEqual(http_call("GET", "/api/auth/me", bearer=user_jwt)[0], 401)

        # User refreshes -> gets updated warehouse_ids and sees the warehouse!
        ref_status, ref_body, _ = http_call("POST", "/api/auth/refresh", headers={"Origin": "http://127.0.0.1:5173"}, opener=opener)
        self.assertEqual(ref_status, 200, ref_body)
        user_jwt2 = ref_body["accessToken"]
        self.assertEqual(http_call("GET", "/api/warehouses", bearer=user_jwt2)[1]["total"], 1)

        # Admin updates role permissions -> user_jwt2 IMMEDIATELY invalidated (401)!
        rp_status, _, _ = http_call(
            "PUT", f"/api/roles/{role['id']}",
            body={"name": role["name"], "description": role["description"], "active": True,
                  "permissionCodes": ["warehouse.read", "users.read"], "version": role["version"]},
            bearer=admin_jwt,
        )
        self.assertEqual(rp_status, 200)
        self.assertEqual(http_call("GET", "/api/auth/me", bearer=user_jwt2)[0], 401)

        # Refresh picks up users.read permission
        ref2 = http_call("POST", "/api/auth/refresh", headers={"Origin": "http://127.0.0.1:5173"}, opener=opener)[1]
        self.assertEqual(http_call("GET", "/api/users", bearer=ref2["accessToken"])[0], 200)

        # Self-disable blocked (409)
        self.assertEqual(http_call("POST", f"/api/users/{self.admin_user_id}/disable", {"version": 0}, bearer=admin_jwt)[0], 409)

        # Disable test user -> active JWT immediately returns 401, login & refresh return 401
        d_status, disabled_u, _ = http_call(
            "POST", f"/api/users/{user['id']}/disable",
            body={"version": updated_u["version"]},
            bearer=admin_jwt,
        )
        self.assertEqual(d_status, 200, disabled_u)
        self.assertEqual(http_call("GET", "/api/auth/me", bearer=ref2["accessToken"])[0], 401)
        self.assertEqual(http_call("POST", "/api/auth/login", {"identifier": user_name, "password": user_pass})[0], 401)
        self.assertEqual(http_call("POST", "/api/auth/refresh", headers={"Origin": "http://127.0.0.1:5173"}, opener=opener)[0], 401)

    def test_03_concurrent_last_super_admin_protection(self):
        admin_login = http_call("POST", "/api/auth/login", {"identifier": self.admin_username, "password": self.admin_password})[1]
        admin_jwt = admin_login["accessToken"]

        # Create a second custom role (non-admin) for concurrent demotion test.
        custom_role_code = f"TEST_NONSYS_{self.run_tag.upper()}"
        r_status, custom_role, _ = http_call(
            "POST", "/api/roles",
            body={"code": custom_role_code, "name": "Test Non-Admin Role", "description": "Concurrency test", "permissionCodes": ["warehouse.read"]},
            bearer=admin_jwt,
        )
        self.assertEqual(r_status, 201, custom_role)
        self.created_roles.append(custom_role["id"])

        # Temporarily disable self.admin_user_id after creating two fresh SUPER_ADMINs (adminA & adminB)
        # Wait: self.admin_user_id cannot disable itself, so create adminA & adminB, disable self via adminA,
        # leaving exactly 2 active SUPER_ADMINs (adminA and adminB) for the race!
        def create_super_admin(suffix, bearer_jwt=admin_jwt):
            uname = f"TEST_AUTH_SA_{suffix}_{self.run_tag}"
            upass = f"SuperPass!{self.run_tag}99"
            st, created, _ = http_call(
                "POST", "/api/users",
                body={
                    "username": uname,
                    "email": f"{uname.lower()}@example.org",
                    "displayName": f"Super Admin {suffix}",
                    "initialPassword": upass,
                    "mustChangePassword": False,
                    "roleIds": [self.super_role_id],
                    "warehouseIds": [],
                    "projectIds": [],
                },
                bearer=bearer_jwt,
            )
            self.assertEqual(st, 201, created)
            self.created_users.append(created["id"])
            tok = http_call("POST", "/api/auth/login", {"identifier": uname, "password": upass})[1]["accessToken"]
            return created, tok

        admin_a, jwt_a = create_super_admin("A")
        admin_b, jwt_b = create_super_admin("B")

        # Disable cls.admin_user_id using admin_a so ONLY admin_a and admin_b remain active SUPER_ADMINs.
        st_dis_seed, _, _ = http_call(
            "POST", f"/api/users/{self.admin_user_id}/disable",
            body={"version": 0},
            bearer=jwt_a,
        )
        self.assertEqual(st_dis_seed, 200)

        # Simultaneous disable of admin_a (by admin_b) and admin_b (by admin_a):
        # Exactly one MUST succeed (200) and one MUST fail with 409 CONFLICT.
        barrier = threading.Barrier(2)

        def race_disable(target_id, version, bearer_tok):
            barrier.wait(timeout=5)
            return http_call("POST", f"/api/users/{target_id}/disable", body={"version": version}, bearer=bearer_tok)[0]

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            f1 = pool.submit(race_disable, admin_a["id"], admin_a["version"], jwt_b)
            f2 = pool.submit(race_disable, admin_b["id"], admin_b["version"], jwt_a)
            statuses = sorted([f1.result(timeout=10), f2.result(timeout=10)])
        # Exactly one MUST succeed (200) and the loser fails either in-service (409 last-admin guard)
        # or at the JWT filter (401 because the winning request disabled the loser's account).
        self.assertIn(statuses, ([200, 409], [200, 401]),
                      f"Expected [200, 409] or [200, 401] in concurrent disable race, got {statuses}")

        active_after_disable = int(mysql_exec(
            "SELECT COUNT(DISTINCT u.id) FROM users u "
            "JOIN user_roles ur ON ur.user_id = u.id "
            "JOIN roles r ON r.id = ur.role_id "
            "WHERE u.active = TRUE AND r.code = 'SUPER_ADMIN' AND r.active = TRUE;"
        ))
        self.assertGreaterEqual(active_after_disable, 1)

        # Determine which of admin_a / admin_b survived, create admin_c, and race role demotion!
        a_check, _, _ = http_call("GET", f"/api/users/{admin_a['id']}", bearer=jwt_a)
        survivor_id, survivor_jwt = (admin_a["id"], jwt_a) if a_check == 200 else (admin_b["id"], jwt_b)
        admin_c, jwt_c = create_super_admin("C", survivor_jwt)
        active_now = int(mysql_exec(
            "SELECT COUNT(DISTINCT u.id) FROM users u "
            "JOIN user_roles ur ON ur.user_id = u.id "
            "JOIN roles r ON r.id = ur.role_id "
            "WHERE u.active = TRUE AND r.code = 'SUPER_ADMIN' AND r.active = TRUE;"
        ))
        self.assertEqual(active_now, 2)
        surv_detail = http_call("GET", f"/api/users/{survivor_id}", bearer=jwt_c)[1]
        c_detail = http_call("GET", f"/api/users/{admin_c['id']}", bearer=survivor_jwt)[1]

        barrier2 = threading.Barrier(2)

        def race_demote(target_id, version, bearer_tok):
            barrier2.wait(timeout=5)
            return http_call(
                "PUT", f"/api/users/{target_id}/roles",
                body={"roleIds": [custom_role["id"]], "version": version},
                bearer=bearer_tok,
            )[0]

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            d1 = pool.submit(race_demote, surv_detail["id"], surv_detail["version"], jwt_c)
            d2 = pool.submit(race_demote, c_detail["id"], c_detail["version"], survivor_jwt)
            demote_statuses = sorted([d1.result(timeout=10), d2.result(timeout=10)])
        self.assertEqual(demote_statuses, [200, 409], f"Expected [200, 409] in concurrent demote race, got {demote_statuses}")

        active_after_demote = int(mysql_exec(
            "SELECT COUNT(DISTINCT u.id) FROM users u "
            "JOIN user_roles ur ON ur.user_id = u.id "
            "JOIN roles r ON r.id = ur.role_id "
            "WHERE u.active = TRUE AND r.code = 'SUPER_ADMIN' AND r.active = TRUE;"
        ))
        self.assertGreaterEqual(active_after_demote, 1)

    def test_05_warehouse_creation_assigns_creator_scope_and_refreshes_local_jwt(self):
        import base64

        dev_admin = mint_dev_token(
            CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
            subject="test-wh-scope-admin",
            audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
            permissions=["users.read", "users.manage", "roles.manage"],
        )
        viewer_role_id = int(mysql_exec("SELECT id FROM roles WHERE code='MANAGEMENT_VIEWER';"))
        creator_username = f"TEST_WHCR_{self.run_tag}"
        other_username = f"TEST_WHOTH_{self.run_tag}"
        password = f"CreatorPass!{self.run_tag}99"

        st1, creator_user, _ = http_call(
            "POST", "/api/users",
            body={
                "username": creator_username,
                "email": f"{creator_username.lower()}@example.org",
                "displayName": "Warehouse Creator",
                "initialPassword": password,
                "mustChangePassword": False,
                "roleIds": [viewer_role_id],
                "warehouseIds": [self.test_wh_id],
                "projectIds": [],
            },
            bearer=dev_admin,
        )
        self.assertEqual(st1, 201, creator_user)
        self.created_users.append(creator_user["id"])

        st2, other_user, _ = http_call(
            "POST", "/api/users",
            body={
                "username": other_username,
                "email": f"{other_username.lower()}@example.org",
                "displayName": "Other User",
                "initialPassword": password,
                "mustChangePassword": False,
                "roleIds": [viewer_role_id],
                "warehouseIds": [self.test_wh_id],
                "projectIds": [],
            },
            bearer=dev_admin,
        )
        self.assertEqual(st2, 201, other_user)
        self.created_users.append(other_user["id"])

        opener_creator, _ = self.new_cookie_opener()
        login_st, login_body, _ = http_call(
            "POST", "/api/auth/login",
            body={"identifier": creator_username, "password": password},
            opener=opener_creator,
        )
        self.assertEqual(login_st, 200, login_body)
        self.assertEqual(login_body["user"]["warehouseIds"], [self.test_wh_id])

        creator_wh_tok = mint_dev_token(
            CONFIG["WAREHOUSE_DEV_SIGNING_KEY"],
            subject=creator_user["subject"],
            audience=CONFIG.get("JWT_AUDIENCE", "soledify-warehouse"),
            permissions=["warehouse.read", "warehouse.manage", "warehouse.create"],
            warehouse_ids=[self.test_wh_id],
        )
        new_wh_code = f"SCWH{self.run_tag[:6].upper()}"
        created_wh_id = None
        try:
            cr_st, created_wh, _ = http_call(
                "POST", "/api/warehouses",
                body={
                    "code": new_wh_code,
                    "name": "Creator Scoped Site",
                    "address": "10 Solar Ave",
                    "city": "Pune",
                    "region": "MH",
                    "postalCode": "411001",
                    "country": "India",
                },
                bearer=creator_wh_tok,
            )
            self.assertEqual(cr_st, 201, created_wh)
            created_wh_id = created_wh["id"]

            # Creator refreshes local session -> refreshed JWT warehouse_ids includes new_wh_id
            ref_st, ref_body, _ = http_call(
                "POST", "/api/auth/refresh",
                headers={"Origin": "http://127.0.0.1:5173", "X-Requested-With": "fetch"},
                opener=opener_creator,
            )
            self.assertEqual(ref_st, 200, ref_body)
            self.assertIn(created_wh_id, ref_body["user"]["warehouseIds"])

            payload_b64 = ref_body["accessToken"].split(".")[1]
            payload_b64 += "=" * (-len(payload_b64) % 4)
            claims = json.loads(base64.urlsafe_b64decode(payload_b64).decode())
            self.assertIn(created_wh_id, claims["warehouse_ids"])
            self.assertNotIn("warehouse.all", claims["permissions"])

            # Other user's refreshed session does NOT gain access automatically
            opener_other, _ = self.new_cookie_opener()
            o_login_st, o_login_body, _ = http_call(
                "POST", "/api/auth/login",
                body={"identifier": other_username, "password": password},
                opener=opener_other,
            )
            self.assertEqual(o_login_st, 200, o_login_body)
            self.assertNotIn(created_wh_id, o_login_body["user"]["warehouseIds"])
        finally:
            mysql_exec(f"DELETE FROM user_warehouse_scopes WHERE user_id IN ({creator_user['id']},{other_user['id']});")
            if created_wh_id is not None:
                mysql_exec(f"DELETE FROM warehouse_activity WHERE warehouse_id = {created_wh_id};")
                mysql_exec(f"DELETE FROM warehouses WHERE id = {created_wh_id};")


if __name__ == "__main__":
    unittest.main(verbosity=2)
