import type { FastifyInstance } from 'fastify';
import { audit, pool } from '../db.ts';
import { bearerToken, fail, requireDevice } from '../auth.ts';
import { config } from '../config.ts';
import { LICENSE_KEY_RE, normalizeLicenseKey, generateLicenseKey } from '../lib/licensekey.ts';
import { signJwt, verifyJwt } from '../lib/jwt.ts';
import { metricInc } from '../lib/metrics.ts';

const MESSAGES: Record<string, string> = {
  invalid_license: 'کد لایسنس نامعتبر است',
  revoked: 'این لایسنس غیرفعال شده است',
  expired: 'لایسنس منقضی شده است',
  device_limit: 'تعداد دستگاه‌های مجاز تکمیل شده است',
  device_revoked: 'این دستگاه از لایسنس حذف شده است',
  trial_used: 'تست رایگان قبلاً برای این دستگاه استفاده شده است',
  trial_disabled: 'تست رایگان در حال حاضر فعال نیست',
};
const STATUS: Record<string, number> = { invalid_license: 404, revoked: 403, expired: 403, device_limit: 403, device_revoked: 403, trial_used: 403, trial_disabled: 403 };

const deviceToken = (licenseId: number, deviceId: string) =>
  signJwt({ typ: 'device', lic: licenseId, did: deviceId }, config.jwtSecret, config.deviceTokenTtlSec);

function versionGt(a: string, b: string): boolean {
  const pa = a.split('.').map((x) => parseInt(x, 10) || 0), pb = b.split('.').map((x) => parseInt(x, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const d = (pa[i] ?? 0) - (pb[i] ?? 0);
    if (d !== 0) return d > 0;
  }
  return false;
}

export async function clientRoutes(app: FastifyInstance) {
  app.post('/license/activate', {
    config: { rateLimit: { max: 10, timeWindow: '1 minute' } },
    schema: { body: { type: 'object', required: ['license_key', 'device_id'], additionalProperties: true, properties: {
      license_key: { type: 'string', maxLength: 64 },
      device_id: { type: 'string', minLength: 3, maxLength: 128 },
      device_name: { type: 'string', maxLength: 80 },
      app_version: { type: 'string', maxLength: 32 },
    } } },
  }, async (req, reply) => {
    const b = req.body as { license_key: string; device_id: string; device_name?: string; app_version?: string };
    const key = normalizeLicenseKey(b.license_key);
    if (!LICENSE_KEY_RE.test(key)) return fail(reply, 404, 'invalid_license', MESSAGES.invalid_license);

    const r = await pool.query<{ code: string; license_id: number; expires_at: Date | null; max_devices: number; devices_used: number }>(
      'SELECT * FROM ifix_activate($1,$2,$3,$4)', [key, b.device_id, b.device_name ?? '', b.app_version ?? '']);
    const row = r.rows[0];
    if (row.code !== 'ok') {
      metricInc('activate_fail');
      await audit('device', 'activate_failed', { code: row.code, license_id: row.license_id, ip: req.ip });
      return fail(reply, STATUS[row.code] ?? 403, row.code, MESSAGES[row.code] ?? 'خطا');
    }
    metricInc('activate_ok');
    await audit('device', 'activate', { license_id: row.license_id, device: b.device_id.slice(0, 8) });
    return {
      ok: true,
      token: deviceToken(row.license_id, b.device_id),
      license_expires_at: row.expires_at,
      max_devices: row.max_devices,
      devices_used: row.devices_used,
    };
  });


  /** One-time 30-day / 1-device trial bound to device_id. */
  app.post('/license/trial', {
    config: { rateLimit: { max: 5, timeWindow: '1 minute' } },
    schema: { body: { type: 'object', required: ['device_id'], additionalProperties: true, properties: {
      device_id: { type: 'string', minLength: 3, maxLength: 128 },
      device_name: { type: 'string', maxLength: 80 },
      app_version: { type: 'string', maxLength: 32 },
    } } },
  }, async (req, reply) => {
    const b = req.body as { device_id: string; device_name?: string; app_version?: string };
    const deviceId = b.device_id.trim();
    if (deviceId.length < 3) return fail(reply, 400, 'bad_request', 'شناسه دستگاه نامعتبر است');

    const claimed = await pool.query('SELECT license_id FROM trial_claims WHERE device_id = $1', [deviceId]);
    if (claimed.rowCount) {
      await audit('device', 'trial_reuse', { device: deviceId.slice(0, 8), ip: req.ip });
      return fail(reply, 403, 'trial_used', MESSAGES.trial_used);
    }

    let key = '';
    let licenseId = 0;
    for (let i = 0; i < 5; i++) {
      key = generateLicenseKey();
      try {
        const ins = await pool.query<{ id: number }>(
          `INSERT INTO licenses (key, label, note, max_devices, duration_days, status)
           VALUES ($1, $2, $3, 1, 30, 'active') RETURNING id`,
          [key, 'تست رایگان', 'trial']);
        licenseId = ins.rows[0].id;
        break;
      } catch (e) {
        if ((e as { code?: string }).code === '23505') continue;
        throw e;
      }
    }
    if (!licenseId) return fail(reply, 500, 'server_error', 'ساخت لایسنس تست ممکن نشد');

    try {
      await pool.query(
        'INSERT INTO trial_claims (device_id, license_id, ip) VALUES ($1,$2,$3)',
        [deviceId, licenseId, req.ip ?? '']);
    } catch (e) {
      if ((e as { code?: string }).code === '23505') {
        await pool.query("UPDATE licenses SET status = 'revoked' WHERE id = $1", [licenseId]);
        return fail(reply, 403, 'trial_used', MESSAGES.trial_used);
      }
      throw e;
    }

    const r = await pool.query<{ code: string; license_id: number; expires_at: Date | null; max_devices: number; devices_used: number }>(
      'SELECT * FROM ifix_activate($1,$2,$3,$4)', [key, deviceId, b.device_name ?? '', b.app_version ?? '']);
    const row = r.rows[0];
    if (row.code !== 'ok') {
      await audit('device', 'trial_activate_failed', { code: row.code, license_id: licenseId, ip: req.ip });
      return fail(reply, STATUS[row.code] ?? 403, row.code, MESSAGES[row.code] ?? 'خطا');
    }
    await audit('device', 'trial_granted', { license_id: licenseId, device: deviceId.slice(0, 8), ip: req.ip });
    return {
      ok: true,
      trial: true,
      license_key: key,
      token: deviceToken(row.license_id, deviceId),
      license_expires_at: row.expires_at,
      max_devices: row.max_devices,
      devices_used: row.devices_used,
    };
  });


  // Accepts an expired token (signature + age still checked): the DB, not the token, decides if the license is still valid.
  app.post('/license/refresh', { config: { rateLimit: { max: 30, timeWindow: '1 minute' } } }, async (req, reply) => {
    const c = verifyJwt(bearerToken(req), config.jwtSecret, { ignoreExp: true, maxAgeSec: config.deviceTokenMaxAgeSec });
    if (!c || c.typ !== 'device') return fail(reply, 401, 'invalid_token', 'نشست نامعتبر است');
    const r = await pool.query<{ code: string; expires_at: Date | null; max_devices: number; devices_used: number }>(
      'SELECT * FROM ifix_check($1,$2)', [c.lic, c.did]);
    const row = r.rows[0];
    if (row.code !== 'ok') return fail(reply, STATUS[row.code] ?? 403, row.code, MESSAGES[row.code] ?? 'خطا');
    return {
      ok: true,
      token: deviceToken(c.lic as number, c.did as string),
      license_expires_at: row.expires_at,
      max_devices: row.max_devices,
      devices_used: row.devices_used,
    };
  });

  app.get('/servers', { preHandler: requireDevice, config: { rateLimit: { max: 60, timeWindow: '1 minute' } } }, async (req, reply) => {
    const c = req.claims!;
    const chk = await pool.query<{ code: string }>('SELECT code FROM ifix_check($1,$2,false)', [c.lic, c.did]);
    const code = chk.rows[0].code;
    if (code !== 'ok') return fail(reply, STATUS[code] ?? 403, code, MESSAGES[code] ?? 'خطا');
    const s = await pool.query(
      `SELECT id, name, link FROM servers
        WHERE active
          AND (
            fail_streak = 0
            OR last_ok_at IS NULL
            OR last_ok_at > now() - interval '6 hours'
          )
        ORDER BY sort, id`
    );
    if ((s.rowCount ?? 0) === 0) metricInc('servers_empty');
    // fallback: if filter emptied list, return all active so clients are not bricked
    const rows = (s.rowCount ?? 0) > 0 ? s.rows : (await pool.query('SELECT id, name, link FROM servers WHERE active ORDER BY sort, id')).rows;
    const updatedAt = new Date().toISOString();
    const etag = '"' + Buffer.from(JSON.stringify(rows.map((r: { id: number }) => r.id))).toString('base64url').slice(0, 24) + '-' + String(rows.length) + '"';
    const inm = String(req.headers['if-none-match'] || '');
    if (inm && inm === etag) return reply.code(304).send();
    reply.header('ETag', etag);
    reply.header('Cache-Control', 'private, max-age=30');
    return { ok: true, servers: rows, updated_at: updatedAt };
  });

  app.get('/app/version', { schema: { querystring: { type: 'object', properties: { v: { type: 'string', maxLength: 32 } } } } }, async (req) => {
    const v = (req.query as { v?: string }).v ?? '0';
    const r = await pool.query('SELECT version, download_url, notes, mandatory FROM app_versions WHERE active ORDER BY version_code DESC LIMIT 1');
    const latest = r.rows[0];
    if (!latest || !versionGt(latest.version, v)) return { ok: true, update_available: false };
    // Policy: the single active latest release is always a forced update.
    return { ok: true, update_available: true, version: latest.version, download_url: latest.download_url, notes: latest.notes, mandatory: true };
  });
}
