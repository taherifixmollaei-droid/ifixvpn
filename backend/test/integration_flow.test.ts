import { test } from "node:test";
import assert from "node:assert/strict";

const BASE = process.env.INTEGRATION_BASE || "http://127.0.0.1:8080/api/v1";
const ADMIN = BASE.replace("/api/v1", "/admin/api");
const ROOT = BASE.replace(/\/api\/v1$/, "");

test("healthz", async () => {
  const r = await fetch(ROOT + "/healthz");
  assert.equal(r.status, 200);
  const j = await r.json();
  assert.equal(j.ok, true);
});

test("P1-2 invalid license activate returns 4xx", async () => {
  const r = await fetch(BASE + "/license/activate", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ license_key: "NOT-A-REAL-KEY-0000", device_id: "itest-bad-" + Date.now() }),
  });
  assert.ok(r.status >= 400 && r.status < 500, "status=" + r.status);
  const j = await r.json();
  assert.equal(j.ok, false);
});

test("P1-4 servers without token returns 401", async () => {
  const r = await fetch(BASE + "/servers");
  assert.equal(r.status, 401);
});

test("P1-4 servers with garbage token returns 401", async () => {
  const r = await fetch(BASE + "/servers", {
    headers: { authorization: "Bearer totally.invalid.token" },
  });
  assert.equal(r.status, 401);
});

test("P1-1/P1-3 activate -> servers flow", async (t) => {
  const user = process.env.ADMIN_USER || "admin";
  const pass = process.env.ADMIN_PASS || "";
  const strict = process.env.INTEGRATION_STRICT === "1";
  if (!pass) {
    if (strict) assert.fail("ADMIN_PASS required in strict mode");
    t.skip("ADMIN_PASS not set");
    return;
  }

  const login = await fetch(ADMIN + "/login", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ username: user, password: pass, otp: process.env.ADMIN_OTP || undefined }),
  }).then((r) => r.json());

  if (login.code === "totp_setup_required" || login.code === "otp_required") {
    if (strict && process.env.ADMIN_TOTP_SECRET) {
      // CI supplies TOTP via smoke; skip detailed here if no otp
    }
    if (!login.token) {
      t.skip("admin 2FA required");
      return;
    }
  }
  if (!login.token) {
    if (strict) assert.fail("admin login failed: " + (login.message || login.code));
    t.skip("admin login failed: " + (login.message || login.code));
    return;
  }

  const adminHdr = { authorization: "Bearer " + login.token, "content-type": "application/json" };
  const created = await fetch(ADMIN + "/licenses", {
    method: "POST",
    headers: adminHdr,
    body: JSON.stringify({ label: "itest", max_devices: 2, duration_days: 7, count: 1 }),
  }).then((r) => r.json());
  const key = created.licenses?.[0]?.key || created.license?.key;
  assert.ok(key, "license key created");

  const device = "itest-device-" + Date.now();
  const actRes = await fetch(BASE + "/license/activate", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ license_key: key, device_id: device, device_name: "integration" }),
  });
  const act = await actRes.json();
  assert.equal(actRes.status, 200);
  assert.equal(act.ok, true);
  assert.ok(act.token);

  const serversRes = await fetch(BASE + "/servers", {
    headers: { authorization: "Bearer " + act.token },
  });
  assert.equal(serversRes.status, 200);
  const servers = await serversRes.json();
  assert.equal(servers.ok, true);
  assert.ok(Array.isArray(servers.servers));
});
