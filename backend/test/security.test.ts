import { test } from "node:test";
import assert from "node:assert/strict";
import { signJwt, verifyJwt } from "../dist/lib/jwt.js";
import { normalizeLicenseKey, LICENSE_KEY_RE, generateLicenseKey } from "../dist/lib/licensekey.js";
import { parseLinks } from "../dist/lib/sublink.js";
import { isPrivateAddress } from "../dist/lib/netguard.js";

test("jwt roundtrip", () => {
  const t = signJwt({ typ: "device", lic: 1, did: "abc" }, "x".repeat(32), 60);
  const c = verifyJwt(t, "x".repeat(32));
  assert.equal(c?.typ, "device");
  assert.equal(c?.lic, 1);
});

test("jwt rejects wrong secret", () => {
  const t = signJwt({ typ: "admin" }, "x".repeat(32), 60);
  assert.equal(verifyJwt(t, "y".repeat(32)), null);
});

test("jwt rejects expired", () => {
  const t = signJwt({ typ: "admin" }, "x".repeat(32), -10);
  assert.equal(verifyJwt(t, "x".repeat(32)), null);
});

test("license key normalize", () => {
  const k = normalizeLicenseKey("abcd efgh ijkl mnop");
  assert.match(k, LICENSE_KEY_RE);
});

test("generate key valid", () => {
  assert.match(generateLicenseKey(), LICENSE_KEY_RE);
});

test("parse vless line", () => {
  const body = "vless://11111111-1111-1111-1111-111111111111@example.com:443?security=tls&type=tcp#test";
  const list = parseLinks(body);
  assert.equal(list.length, 1);
  assert.ok(list[0].link.startsWith("vless://"));
});

test("private addresses", () => {
  assert.equal(isPrivateAddress("127.0.0.1"), true);
  assert.equal(isPrivateAddress("10.0.0.1"), true);
  assert.equal(isPrivateAddress("8.8.8.8"), false);
});
