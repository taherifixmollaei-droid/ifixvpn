import { test } from "node:test";
import assert from "node:assert/strict";

const BASE = process.env.INTEGRATION_BASE || "http://127.0.0.1:8080/api/v1";

test("healthz", async () => {
  const r = await fetch(BASE.replace(/\/api\/v1$/, "") + "/healthz");
  assert.equal(r.status, 200);
});

test("activate -> refresh -> servers flow", async (t) => {
  const user = process.env.ADMIN_USER || "admin";
  const pass = process.env.ADMIN_PASS || "";
  if (!pass) {
    t.skip("ADMIN_PASS not set");
    return;
  }
  const login = await fetch(BASE.replace("/api/v1", "/admin/api") + "/login", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ username: user, password: pass }),
  }).then((r) => r.json());
  if (login.code === "totp_setup_required" || login.code === "otp_required") {
    t.skip("admin 2FA required");
    return;
  }
  if (!login.token) {
    t.skip("admin login failed: " + (login.message || login.code));
    return;
  }
  const adminHdr = { authorization: "Bearer " + login.token, "content-type": "application/json" };
  const created = await fetch(BASE.replace("/api/v1", "/admin/api") + "/licenses", {
    method: "POST",
    headers: adminHdr,
    body: JSON.stringify({ label: "itest", max_devices: 2, duration_days: 7, count: 1 }),
  }).then((r) => r.json());
  const key = created.licenses?.[0]?.key || created.license?.key;
  assert.ok(key, "license key created");

  const device = "itest-device-" + Date.now();
  const act = await fetch(BASE + "/license/activate", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ license_key: key, device_id: device, device_name: "integration" }),
  }).then((r) => r.json());
  assert.equal(act.ok, true);
  assert.ok(act.token);

  const ref = await fetch(BASE + "/license/refresh", {
    method: "POST",
    headers: { authorization: "Bearer " + act.token, "content-type": "application/json" },
    body: "{}",
  }).then((r) => r.json());
  assert.equal(ref.ok, true);

  const servers = await fetch(BASE + "/servers", {
    headers: { authorization: "Bearer " + act.token },
  }).then((r) => r.json());
  assert.equal(servers.ok, true);
  assert.ok(Array.isArray(servers.servers));
});
