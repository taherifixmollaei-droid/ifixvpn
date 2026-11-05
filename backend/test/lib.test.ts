import { test } from 'node:test';
import assert from 'node:assert/strict';
import { signJwt, verifyJwt } from '../src/lib/jwt.ts';
import { hashPassword, verifyPassword } from '../src/lib/password.ts';
import { generateLicenseKey, normalizeLicenseKey, LICENSE_KEY_RE } from '../src/lib/licensekey.ts';
import { parseLinks } from '../src/lib/sublink.ts';
import { isPrivateAddress } from '../src/lib/netguard.ts';

const S = 'x'.repeat(40);

test('jwt roundtrip, tamper, expiry, alg none, ignoreExp/maxAge', () => {
  const t = signJwt({ sub: 7, did: 'abc' }, S, 60, 1_000_000);
  assert.equal(verifyJwt(t, S, { nowMs: 1_030_000 })?.sub, 7);
  assert.equal(verifyJwt(t, S, { nowMs: 1_061_000 }), null);                      // expired
  assert.equal(verifyJwt(t, S, { nowMs: 1_061_000, ignoreExp: true })?.did, 'abc');
  assert.equal(verifyJwt(t, S, { nowMs: 1_000_000 + 40 * 86400_000, ignoreExp: true, maxAgeSec: 30 * 86400 }), null);
  assert.equal(verifyJwt(t, 'y'.repeat(40), { nowMs: 1_010_000 }), null);          // wrong secret
  const [h, p] = t.split('.');
  const forged = Buffer.from(JSON.stringify({ ...JSON.parse(Buffer.from(p, 'base64url').toString()), sub: 1 })).toString('base64url');
  assert.equal(verifyJwt(`${h}.${forged}.${t.split('.')[2]}`, S, { nowMs: 1_010_000 }), null);
  const none = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  assert.equal(verifyJwt(`${none}.${p}.`, S, { nowMs: 1_010_000 }), null);
});

test('password hash/verify', async () => {
  const h = await hashPassword('s3cret-Pass');
  assert.ok(h.startsWith('scrypt$'));
  assert.equal(await verifyPassword('s3cret-Pass', h), true);
  assert.equal(await verifyPassword('wrong', h), false);
  assert.equal(await verifyPassword('x', 'garbage'), false);
  assert.notEqual(h, await hashPassword('s3cret-Pass')); // random salt
});

test('license keys', () => {
  for (let i = 0; i < 200; i++) assert.match(generateLicenseKey(), LICENSE_KEY_RE);
  assert.equal(new Set(Array.from({ length: 500 }, generateLicenseKey)).size, 500);
  assert.equal(normalizeLicenseKey(' abcd efgh-ijkl_mnop '), 'ABCD-EFGH-IJKL-MNOP');
});

test('parseLinks: plain, base64, junk, dupes, names', () => {
  const vmessJson = JSON.stringify({ add: '1.2.3.4', port: '443', id: 'uuid-1', ps: 'Germany 1', net: 'ws' });
  const vmess = 'vmess://' + Buffer.from(vmessJson).toString('base64');
  const vless = 'vless://11111111-2222-3333-4444-555555555555@example.com:443?type=ws&security=tls#%D8%A2%D9%84%D9%85%D8%A7%D9%86';
  const trojan = 'trojan://pass@t.example.com:443?security=tls#TR';
  const plain = [vmess, vless, trojan, vless, 'http://evil', 'vless://@nohost:1', '', 'garbage'].join('\n');
  const a = parseLinks(plain);
  assert.deepEqual(a.map((s) => s.name), ['Germany 1', 'آلمان', 'TR']);
  const b = parseLinks(Buffer.from([vless, trojan].join('\n')).toString('base64'));
  assert.equal(b.length, 2);
  assert.equal(parseLinks('hello world').length, 0);
});

test('netguard private ranges', () => {
  for (const ip of ['127.0.0.1', '10.1.2.3', '192.168.1.1', '172.20.0.1', '169.254.169.254', '::1', 'fd00::1', '::ffff:10.0.0.1', '100.64.0.1'])
    assert.equal(isPrivateAddress(ip), true, ip);
  for (const ip of ['8.8.8.8', '1.1.1.1', '172.32.0.1', '2606:4700::1111'])
    assert.equal(isPrivateAddress(ip), false, ip);
});
