import type { FastifyInstance } from 'fastify';
import { audit, pool } from '../db.ts';
import { fail, requireAdminOrSetup } from '../auth.ts';
import { config } from '../config.ts';
import { signJwt } from '../lib/jwt.ts';
import { verifyPassword } from '../lib/password.ts';
import { newTotpSecret, otpauthUri, verifyTotp } from '../lib/totp.ts';

/** Public: the app uploads the stack trace of a crash on its next start. No license key, no account data. */
export async function crashPublicRoutes(app: FastifyInstance) {
  app.post('/app/crash', {
    config: { rateLimit: { max: 5, timeWindow: '1 minute' } },
    bodyLimit: 32 * 1024,
    schema: { body: { type: 'object', required: ['trace'], properties: {
      app_version: { type: 'string', maxLength: 32 }, android: { type: 'string', maxLength: 16 },
      device: { type: 'string', maxLength: 80 }, trace: { type: 'string', maxLength: 8000 },
    } } },
  }, async (req) => {
    const b = req.body as { app_version?: string; android?: string; device?: string; trace: string };
    await pool.query('INSERT INTO crash_reports (app_version, android, device, trace) VALUES ($1,$2,$3,$4)',
      [b.app_version ?? '', b.android ?? '', b.device ?? '', b.trace]);
    await pool.query('DELETE FROM crash_reports WHERE id < (SELECT COALESCE(max(id), 0) - 1000 FROM crash_reports)');   // keep the latest 1000
    return { ok: true };
  });
}

const csvCell = (v: unknown) => {
  let s = v instanceof Date ? v.toISOString() : String(v ?? '');
  if (/^[=+\-@\t\r]/.test(s)) s = "'" + s;          // neutralise spreadsheet formula injection (contact is customer-supplied)
  return /[",\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
};

/** Registered inside the authenticated admin scope. */
export async function adminOpsRoutes(api: FastifyInstance) {
  const adminId = (req: any) => req.claims!.adm as number;
  const actor = (req: any) => String(req.claims?.usr ?? 'admin');

  // ---------- 2FA ----------
  api.get('/2fa', async (req) => {
    const r = await pool.query('SELECT totp_enabled FROM admins WHERE id = $1', [adminId(req)]);
    return { ok: true, enabled: !!r.rows[0]?.totp_enabled };
  });

  // Step 1: generate a secret (not active until confirmed with a valid code).
  api.post('/2fa/setup', async (req, reply) => {
    const id = adminId(req);
    const cur = await pool.query('SELECT username, totp_enabled FROM admins WHERE id = $1', [id]);
    if (!cur.rowCount) return fail(reply, 404, 'not_found', 'ادمین پیدا نشد');
    if (cur.rows[0].totp_enabled) return fail(reply, 409, 'already_enabled', 'ورود دومرحله‌ای از قبل فعال است');
    const secret = newTotpSecret();
    await pool.query('UPDATE admins SET totp_secret = $2 WHERE id = $1', [id, secret]);
    return { ok: true, secret, uri: otpauthUri(secret, cur.rows[0].username) };
  });

  // Step 2: confirm with a code from the authenticator app.
  api.post('/2fa/enable', { schema: { body: { type: 'object', required: ['otp'], properties: { otp: { type: 'string', maxLength: 8 } } } } }, async (req, reply) => {
    const id = adminId(req);
    const r = await pool.query<{ totp_secret: string | null; totp_enabled: boolean; totp_last_step: string }>('SELECT totp_secret, totp_enabled, totp_last_step FROM admins WHERE id = $1', [id]);
    const a = r.rows[0];
    if (!a?.totp_secret) return fail(reply, 400, 'no_secret', 'ابتدا کلید را بسازید');
    if (a.totp_enabled) return fail(reply, 409, 'already_enabled', 'ورود دومرحله‌ای از قبل فعال است');
    const step = verifyTotp(a.totp_secret, (req.body as { otp: string }).otp, Date.now(), Number(a.totp_last_step));
    if (step === null) return fail(reply, 400, 'bad_otp', 'کد نادرست است');
    await pool.query('UPDATE admins SET totp_enabled = true, totp_last_step = $2 WHERE id = $1', [id, step]);
    await audit(actor(req), '2fa_enabled');
    const usr = String(req.claims?.usr ?? '');
    const token = signJwt({ typ: 'admin', adm: id, usr }, config.jwtSecret, config.adminTokenTtlSec);
    return { ok: true, token, message: 'ورود دومرحله‌ای فعال شد' };
  });

  api.post('/2fa/disable', { schema: { body: { type: 'object', required: ['password', 'otp'], properties: { password: { type: 'string' }, otp: { type: 'string', maxLength: 8 } } } } }, async (req, reply) => {
    const id = adminId(req);
    const b = req.body as { password: string; otp: string };
    const r = await pool.query<{ password_hash: string; totp_secret: string | null; totp_enabled: boolean; totp_last_step: string }>('SELECT password_hash, totp_secret, totp_enabled, totp_last_step FROM admins WHERE id = $1', [id]);
    const a = r.rows[0];
    if (!a || !(await verifyPassword(b.password, a.password_hash))) return fail(reply, 403, 'bad_credentials', 'رمز اشتباه است');
    if (!a.totp_enabled || !a.totp_secret) return fail(reply, 409, 'not_enabled', 'ورود دومرحله‌ای فعال نیست');
    if (verifyTotp(a.totp_secret, b.otp, Date.now(), Number(a.totp_last_step)) === null) return fail(reply, 400, 'bad_otp', 'کد نادرست است');
    await pool.query('UPDATE admins SET totp_enabled = false, totp_secret = NULL, totp_last_step = 0 WHERE id = $1', [id]);
    await audit(actor(req), '2fa_disabled');
    return { ok: true };
  });

  // ---------- sales report ----------
  api.get('/reports/sales', { schema: { querystring: { type: 'object', properties: { days: { type: 'integer', minimum: 1, maximum: 365, default: 30 } } } } }, async (req) => {
    const { days = 30 } = req.query as { days?: number };
    const tz = 'Asia/Tehran';
    const [tot, daily, byPlan, byMethod] = await Promise.all([
      pool.query(`SELECT
          count(*) FILTER (WHERE status='paid')::int AS paid_orders,
          COALESCE(sum(amount) FILTER (WHERE status='paid'), 0)::float8 AS revenue,
          count(*) FILTER (WHERE status='paid' AND renew_license_id IS NOT NULL)::int AS renewals,
          count(*) FILTER (WHERE status='pending')::int AS pending_orders,
          COALESCE(sum(amount) FILTER (WHERE status='pending'), 0)::float8 AS pending_amount
        FROM orders WHERE created_at >= now() - make_interval(days => $1)`, [days]),
      pool.query(`SELECT to_char(d, 'YYYY-MM-DD') AS day, COALESCE(x.n, 0)::int AS orders, COALESCE(x.s, 0)::float8 AS revenue
          FROM generate_series((now() AT TIME ZONE $2)::date - ($1::int - 1), (now() AT TIME ZONE $2)::date, interval '1 day') d
          LEFT JOIN (SELECT (paid_at AT TIME ZONE $2)::date AS dd, count(*) AS n, sum(amount) AS s FROM orders WHERE status='paid' GROUP BY 1) x ON x.dd = d::date
         ORDER BY d`, [days, tz]),
      pool.query(`SELECT plan_name, count(*)::int AS orders, sum(amount)::float8 AS revenue FROM orders
         WHERE status='paid' AND paid_at >= now() - make_interval(days => $1) GROUP BY plan_name ORDER BY revenue DESC`, [days]),
      pool.query(`SELECT method, count(*)::int AS orders, sum(amount)::float8 AS revenue FROM orders
         WHERE status='paid' AND paid_at >= now() - make_interval(days => $1) GROUP BY method ORDER BY revenue DESC`, [days]),
    ]);
    return { ok: true, days, timezone: tz, totals: tot.rows[0], daily: daily.rows, by_plan: byPlan.rows, by_method: byMethod.rows };
  });

  api.get('/reports/orders.csv', async (req, reply) => {
    const r = await pool.query(`SELECT id, created_at, paid_at, status, method, plan_name, amount::float8 AS amount, duration_days, max_devices, contact, tracking, ref_id
        FROM orders ORDER BY id DESC LIMIT 20000`);
    const cols = ['id', 'created_at', 'paid_at', 'status', 'method', 'plan_name', 'amount', 'duration_days', 'max_devices', 'contact', 'tracking', 'ref_id'];
    const lines = [cols.join(','), ...r.rows.map((row) => cols.map((c) => csvCell(row[c])).join(','))];
    await audit(actor(req), 'orders_exported', { rows: r.rowCount });
    return reply.header('content-type', 'text/csv; charset=utf-8').header('content-disposition', 'attachment; filename="orders.csv"').send('﻿' + lines.join('\n'));
  });

  // ---------- crash reports ----------
  api.get('/crashes', async () => ({ ok: true, crashes: (await pool.query('SELECT id, at, app_version, android, device, trace FROM crash_reports ORDER BY id DESC LIMIT 100')).rows }));
  api.delete('/crashes', async (req) => { await pool.query('DELETE FROM crash_reports'); await audit(actor(req), 'crashes_cleared'); return { ok: true }; });
}
