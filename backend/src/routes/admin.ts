import type { FastifyInstance } from 'fastify';
import { audit, pool } from '../db.ts';
import { metricsSnapshot, metricGet } from '../lib/metrics.ts';
import { fail, requireAdmin, requireAdminOrSetup } from '../auth.ts';
import { config } from '../config.ts';
import { signJwt } from '../lib/jwt.ts';
import { hashPassword, verifyPassword } from '../lib/password.ts';
import { generateLicenseKey } from '../lib/licensekey.ts';
import { parseLinks } from '../lib/sublink.ts';
import { assertPublicUrl } from '../lib/netguard.ts';
import { syncSubscription } from '../subscription.ts';
import { adminStoreRoutes } from './adminStore.ts';
import { adminOpsRoutes } from './ops.ts';
import { verifyTotp } from '../lib/totp.ts';


const requireRole = (...roles: string[]) => async (req: any, reply: any) => {
  const id = req.claims?.adm;
  const r = await pool.query<{ role: string }>("SELECT role FROM admins WHERE id = $1", [id]);
  if (!r.rowCount || !roles.includes(r.rows[0].role)) {
    return fail(reply, 403, "forbidden", "دسترسی کافی نیست");
  }
};
const requireOwner = requireRole("owner");
const requireStaff = requireRole("owner", "support");

const idParam = { type: 'object', required: ['id'], properties: { id: { type: 'integer' } } };

export async function adminRoutes(app: FastifyInstance) {
  const actor = (req: { claims?: Record<string, unknown> }) => String(req.claims?.['usr'] ?? 'admin');

  // ---------- auth ----------
  app.post('/login', {
    config: { rateLimit: { max: 5, timeWindow: '1 minute' } },
    schema: { body: { type: 'object', required: ['username', 'password'], properties: {
      username: { type: 'string', maxLength: 64 },
      password: { type: 'string', maxLength: 200 },
      otp: { type: 'string', maxLength: 8 },
    } } },
  }, async (req, reply) => {
    const b = req.body as { username: string; password: string; otp?: string };
    const r = await pool.query<{ id: number; password_hash: string; totp_enabled: boolean; totp_secret: string | null; totp_last_step: string | null }>(
      'SELECT id, password_hash, COALESCE(totp_enabled, false) AS totp_enabled, totp_secret, totp_last_step FROM admins WHERE username = $1',
      [b.username],
    );
    // verify against a dummy hash when the user is unknown, so timing doesn't reveal valid usernames
    const hash = r.rows[0]?.password_hash ?? 'scrypt$16384$AAAAAAAAAAAAAAAAAAAAAA==$AAAA';
    const ok = await verifyPassword(b.password, hash);
    if (!ok || !r.rowCount) { await audit(b.username, 'admin_login_failed', { ip: req.ip }); return fail(reply, 401, 'bad_credentials', 'نام کاربری یا رمز اشتباه است'); }
    const adm = r.rows[0];
    if (!adm.totp_enabled) {
      // Force enrollment: password OK but no full session until 2FA is enabled.
      const setupToken = signJwt({ typ: 'admin_setup', adm: adm.id, usr: b.username }, config.jwtSecret, 15 * 60);
      await audit(b.username, 'admin_login_needs_2fa', { ip: req.ip });
      return reply.code(403).send({
        ok: false,
        code: 'totp_setup_required',
        message: 'برای ادامه باید ورود دومرحله‌ای را فعال کنید',
        setup_token: setupToken,
      });
    }
    if (!b.otp) {
      return reply.code(401).send({ ok: false, code: 'otp_required', message: 'کد ورود دومرحله‌ای لازم است' });
    }
    if (!adm.totp_secret) {
      return fail(reply, 403, 'otp_misconfigured', '۲FA فعال است ولی کلید تنظیم نشده');
    }
    const step = verifyTotp(adm.totp_secret, b.otp, Date.now(), Number(adm.totp_last_step || 0));
    if (step === null) {
      await audit(b.username, 'admin_login_otp_failed', { ip: req.ip });
      return fail(reply, 401, 'bad_otp', 'کد ورود دومرحله‌ای اشتباه است');
    }
    await pool.query('UPDATE admins SET totp_last_step = $2 WHERE id = $1', [adm.id, String(step)]);
    await audit(b.username, 'admin_login', { ip: req.ip, totp: true });
    return { ok: true, token: signJwt({ typ: 'admin', adm: adm.id, usr: b.username }, config.jwtSecret, config.adminTokenTtlSec) };
  });

    // Forced 2FA enrollment + ops (accepts admin_setup token)
  app.register(async (setupApi) => {
    setupApi.addHook('preHandler', requireAdminOrSetup);
    await adminOpsRoutes(setupApi);
  });

app.register(async (api) => {
    api.addHook('preHandler', requireAdmin);

    api.get("/metrics", async () => {
      const r = await pool.query(`SELECT
        (SELECT count(*)::int FROM licenses WHERE status = 'active') AS licenses_active,
        (SELECT count(*)::int FROM devices WHERE NOT revoked) AS devices_active,
        (SELECT count(*)::int FROM servers WHERE active) AS servers_active,
        (SELECT count(*)::int FROM servers WHERE active AND fail_streak = 0) AS servers_healthy,
        (SELECT count(*)::int FROM orders WHERE status = 'paid' AND created_at > now() - interval '24 hours') AS orders_paid_24h,
        (SELECT count(*)::int FROM logs WHERE at > now() - interval '1 hour') AS audit_events_1h
      `);
      return {
        ok: true,
        metrics: r.rows[0],
        process: metricsSnapshot(),
        ts: new Date().toISOString(),
      };
    });

    /** P1-7: compact system health for dashboard */
    api.get("/ops/health", async () => {
      let db_ok = false;
      try {
        await pool.query("SELECT 1");
        db_ok = true;
      } catch { /* */ }
      const r = await pool.query<{ active: number; healthy: number }>(
        `SELECT
           (SELECT count(*)::int FROM servers WHERE active) AS active,
           (SELECT count(*)::int FROM servers WHERE active AND (fail_streak = 0 OR last_ok_at > now() - interval '6 hours')) AS healthy`
      );
      const active = r.rows[0]?.active ?? 0;
      const healthy = r.rows[0]?.healthy ?? 0;
      return {
        ok: true,
        db_ok,
        servers_active: active,
        servers_healthy: healthy,
        activate_ok: metricGet("activate_ok"),
        activate_fail: metricGet("activate_fail"),
        servers_empty_hits: metricGet("servers_empty"),
        uptime_sec: Math.floor(process.uptime()),
        warn_no_servers: active === 0,
        ts: new Date().toISOString(),
      };
    });

    api.register(adminStoreRoutes);
    
    api.post('/password', { preHandler: requireOwner, schema: { body: { type: 'object', required: ['current', 'next'], properties: { current: { type: 'string' }, next: { type: 'string', minLength: 10, maxLength: 200 } } } } }, async (req, reply) => {
      const b = req.body as { current: string; next: string };
      const id = req.claims!.adm as number;
      const r = await pool.query<{ password_hash: string }>('SELECT password_hash FROM admins WHERE id = $1', [id]);
      if (!r.rowCount || !(await verifyPassword(b.current, r.rows[0].password_hash))) return fail(reply, 403, 'bad_credentials', 'رمز فعلی اشتباه است');
      await pool.query('UPDATE admins SET password_hash = $2 WHERE id = $1', [id, await hashPassword(b.next)]);
      await audit(actor(req), 'admin_password_changed');
      return { ok: true };
    });

    // ---------- dashboard ----------
    api.get('/stats', async () => {
      const r = await pool.query(`SELECT
        (SELECT count(*) FROM licenses)::int AS licenses,
        (SELECT count(*) FROM licenses WHERE status='active' AND (expires_at IS NULL OR expires_at > now()))::int AS active_licenses,
        (SELECT count(*) FROM licenses WHERE status='active' AND expires_at IS NOT NULL AND expires_at < now())::int AS expired_licenses,
        (SELECT count(*) FROM licenses WHERE status='active' AND expires_at IS NOT NULL AND expires_at BETWEEN now() AND now() + interval '7 days')::int AS expiring_7d,
        (SELECT count(*) FROM licenses WHERE status='revoked')::int AS revoked_licenses,
        (SELECT count(*) FROM devices WHERE NOT revoked)::int AS devices,
        (SELECT count(*) FROM devices WHERE NOT revoked AND last_seen > now() - interval '24 hours')::int AS devices_24h,
        (SELECT count(*) FROM servers WHERE active)::int AS servers,
        (SELECT count(*) FROM subscriptions)::int AS subscriptions,
        (SELECT count(*) FROM orders WHERE status='pending')::int AS pending_orders,
        (SELECT count(*) FROM orders WHERE status='paid' AND paid_at::date = CURRENT_DATE)::int AS orders_today,
        (SELECT coalesce(sum(amount),0)::float8 FROM orders WHERE status='paid' AND paid_at::date = CURRENT_DATE) AS revenue_today,
        (SELECT coalesce(sum(amount),0)::float8 FROM orders WHERE status='paid' AND paid_at > now() - interval '7 days') AS revenue_7d,
        (SELECT coalesce(sum(amount),0)::float8 FROM orders WHERE status='paid' AND paid_at > now() - interval '30 days') AS revenue_30d,
        (SELECT count(*) FROM trial_claims)::int AS trials_total,
        (SELECT count(*) FROM trial_claims WHERE claimed_at > now() - interval '30 days')::int AS trials_30d,
        (SELECT count(*) FROM crash_reports WHERE at > now() - interval '7 days')::int AS crashes_7d,
        (SELECT version FROM app_versions WHERE active ORDER BY version_code DESC LIMIT 1) AS app_version`);
      const conv = await pool.query(`SELECT
        (SELECT count(*) FROM trial_claims)::int AS trials,
        (SELECT count(DISTINCT d.device_id) FROM trial_claims t
           JOIN devices d ON d.device_id = t.device_id
           JOIN licenses l ON l.id = d.license_id
           JOIN orders o ON o.license_id = l.id AND o.status = 'paid')::int AS trial_buyers`);
      const pending = await pool.query(
        `SELECT o.id, o.public_id, o.plan_name, o.amount::float8 AS amount, o.method, o.contact, o.tracking, o.created_at
           FROM orders o WHERE o.status='pending' ORDER BY o.created_at DESC LIMIT 8`);
      const c = conv.rows[0] || { trials: 0, trial_buyers: 0 };
      const rate = c.trials > 0 ? Math.round((c.trial_buyers / c.trials) * 1000) / 10 : 0;
      return { ok: true, ...r.rows[0], trial_buyers: c.trial_buyers, trial_conversion_pct: rate, pending_list: pending.rows };
    });

    // ---------- licenses ----------
    api.get('/licenses', { schema: { querystring: { type: 'object', properties: {
      q: { type: 'string', maxLength: 64 },
      status: { type: 'string', enum: ['active', 'revoked', 'expired', 'expiring_7d', 'all'] },
      limit: { type: 'integer', minimum: 1, maximum: 200, default: 100 },
      offset: { type: 'integer', minimum: 0, default: 0 },
    } } } }, async (req) => {
      const { q = '', status = 'all', limit = 100, offset = 0 } = req.query as { q?: string; status?: string; limit?: number; offset?: number };
      const like = `%${q.replace(/[%_\\]/g, '\\$&')}%`;
      const filters: string[] = ["($1 = '' OR l.key ILIKE $2 OR l.label ILIKE $2 OR l.note ILIKE $2)"];
      if (status === 'active') filters.push("l.status = 'active' AND (l.expires_at IS NULL OR l.expires_at > now())");
      else if (status === 'revoked') filters.push("l.status = 'revoked'");
      else if (status === 'expired') filters.push("l.status = 'active' AND l.expires_at IS NOT NULL AND l.expires_at < now()");
      else if (status === 'expiring_7d') filters.push("l.status = 'active' AND l.expires_at IS NOT NULL AND l.expires_at BETWEEN now() AND now() + interval '7 days'");
      const r = await pool.query(
        `SELECT l.*, (SELECT count(*) FROM devices d WHERE d.license_id = l.id AND NOT d.revoked)::int AS devices_used,
                count(*) OVER()::int AS total
           FROM licenses l WHERE ${filters.join(" AND ")}
          ORDER BY l.id DESC LIMIT $3 OFFSET $4`, [q, like, limit, offset]);
      return { ok: true, total: r.rows[0]?.total ?? 0, licenses: r.rows.map(({ total, ...x }) => x) };
    });

    api.get('/licenses/:id', { schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const r = await pool.query(
        `SELECT l.*, (SELECT count(*) FROM devices d WHERE d.license_id = l.id AND NOT d.revoked)::int AS devices_used
           FROM licenses l WHERE l.id = $1`, [id]);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'لایسنس پیدا نشد');
      const devices = await pool.query(
        `SELECT id, device_id, device_name, app_version, last_seen, revoked, created_at
           FROM devices WHERE license_id = $1 ORDER BY last_seen DESC NULLS LAST LIMIT 50`, [id]);
      const logs = await pool.query(
        `SELECT actor, action, detail, at FROM logs
          WHERE detail->>'license_id' = $1 OR detail->>'id' = $1
          ORDER BY at DESC LIMIT 30`, [String(id)]);
      return { ok: true, license: r.rows[0], devices: devices.rows, audit: logs.rows };
    });


    api.post('/licenses', { schema: { body: { type: 'object', properties: {
      label: { type: 'string', maxLength: 120 }, note: { type: 'string', maxLength: 500 },
      max_devices: { type: 'integer', minimum: 1, maximum: 1000, default: 1 },
      duration_days: { type: ['integer', 'null'], minimum: 1, maximum: 3650 },
      count: { type: 'integer', minimum: 1, maximum: 200, default: 1 },
    } } } }, async (req) => {
      const b = req.body as { label?: string; note?: string; max_devices?: number; duration_days?: number | null; count?: number };
      const made: Array<Record<string, unknown>> = [];
      for (let guard = 0; made.length < (b.count ?? 1) && guard < 1000; guard++) {
        const r = await pool.query(
          'INSERT INTO licenses (key, label, note, max_devices, duration_days) VALUES ($1,$2,$3,$4,$5) ON CONFLICT (key) DO NOTHING RETURNING *',
          [generateLicenseKey(), b.label ?? '', b.note ?? '', b.max_devices ?? 1, b.duration_days ?? null]);
        if (r.rowCount) made.push(r.rows[0]);
      }
      await audit(actor(req), 'license_create', { count: made.length, label: b.label ?? '' });
      return { ok: true, licenses: made };
    });

    api.patch('/licenses/:id', { schema: { params: idParam, body: { type: 'object', additionalProperties: false, properties: {
      label: { type: 'string', maxLength: 120 }, note: { type: 'string', maxLength: 500 }, tags: { type: 'string', maxLength: 120 },
      max_devices: { type: 'integer', minimum: 1, maximum: 1000 },
      status: { enum: ['active', 'revoked'] },
      extend_days: { type: 'integer', minimum: -3650, maximum: 3650 },
      expires_at: { type: ['string', 'null'], format: 'date-time' },
    } } } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const b = req.body as Record<string, unknown>;
      const sets: string[] = []; const vals: unknown[] = [id];
      const add = (col: string, v: unknown) => { vals.push(v); sets.push(`${col} = $${vals.length}`); };
      for (const k of ['label', 'note', 'tags', 'max_devices', 'status']) if (k in b) add(k, b[k]);
      if ('expires_at' in b) add('expires_at', b.expires_at);
      if (typeof b.extend_days === 'number') { vals.push(b.extend_days); sets.push(`expires_at = coalesce(expires_at, now()) + make_interval(days => $${vals.length})`); }
      if (!sets.length) return fail(reply, 400, 'bad_request', 'تغییری ارسال نشده');
      const r = await pool.query(`UPDATE licenses SET ${sets.join(', ')} WHERE id = $1 RETURNING *`, vals);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'لایسنس پیدا نشد');
      await audit(actor(req), 'license_update', { id, ...b });
      return { ok: true, license: r.rows[0] };
    });

    api.delete('/licenses/:id', { schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const r = await pool.query('DELETE FROM licenses WHERE id = $1', [id]);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'لایسنس پیدا نشد');
      await audit(actor(req), 'license_delete', { id });
      return { ok: true };
    });

    api.post('/licenses/bulk', { preHandler: requireOwner, schema: { body: { type: 'object', required: ['ids', 'action'], properties: {
      ids: { type: 'array', minItems: 1, maxItems: 200, items: { type: 'integer' } },
      action: { enum: ['revoke', 'activate', 'extend'] },
      days: { type: 'integer', minimum: 1, maximum: 3650, default: 30 },
    } } } }, async (req) => {
      const b = req.body as { ids: number[]; action: string; days?: number };
      let n = 0;
      if (b.action === 'revoke') {
        const r = await pool.query("UPDATE licenses SET status='revoked', updated_at=now() WHERE id = ANY($1::int[])", [b.ids]);
        n = r.rowCount ?? 0;
      } else if (b.action === 'activate') {
        const r = await pool.query("UPDATE licenses SET status='active', updated_at=now() WHERE id = ANY($1::int[])", [b.ids]);
        n = r.rowCount ?? 0;
      } else {
        const r = await pool.query(
          "UPDATE licenses SET expires_at = coalesce(expires_at, now()) + make_interval(days => $2), updated_at=now() WHERE id = ANY($1::int[])",
          [b.ids, b.days ?? 30]);
        n = r.rowCount ?? 0;
      }
      await audit(actor(req), 'license_bulk', { action: b.action, n, ids: b.ids.length });
      return { ok: true, updated: n };
    });

    api.get('/licenses/export', async (req, reply) => {
      const r = await pool.query(
        `SELECT key, label, note, tags, max_devices, status, expires_at, created_at,
                (SELECT count(*) FROM devices d WHERE d.license_id = l.id AND NOT d.revoked)::int AS devices_used
           FROM licenses l ORDER BY id DESC LIMIT 5000`);
      const esc = (v: unknown) => `"${String(v ?? '').replace(/"/g, '""')}"`;
      const lines = ['key,label,note,tags,max_devices,status,expires_at,created_at,devices_used'];
      for (const row of r.rows) {
        lines.push([row.key, row.label, row.note, row.tags, row.max_devices, row.status, row.expires_at, row.created_at, row.devices_used].map(esc).join(','));
      }
      await audit(actor(req), 'licenses_exported', { rows: r.rowCount });
      return reply.header('content-type', 'text/csv; charset=utf-8')
        .header('content-disposition', 'attachment; filename="licenses.csv"')
        .send('\ufeff' + lines.join('\n'));
    });


    api.get('/licenses/:id/devices', { schema: { params: idParam } }, async (req) => {
      const { id } = req.params as { id: number };
      const r = await pool.query('SELECT id, device_id, device_name, app_version, revoked, first_seen, last_seen FROM devices WHERE license_id = $1 ORDER BY last_seen DESC', [id]);
      return { ok: true, devices: r.rows };
    });

    api.patch('/devices/:id', { schema: { params: idParam, body: { type: 'object', required: ['revoked'], properties: { revoked: { type: 'boolean' } } } } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const { revoked } = req.body as { revoked: boolean };
      const r = await pool.query('UPDATE devices SET revoked = $2 WHERE id = $1 RETURNING id, license_id', [id, revoked]);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'دستگاه پیدا نشد');
      await audit(actor(req), revoked ? 'device_revoke' : 'device_restore', { id });
      return { ok: true };
    });

    api.delete('/devices/:id', { schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const r = await pool.query('DELETE FROM devices WHERE id = $1', [id]);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'دستگاه پیدا نشد');
      await audit(actor(req), 'device_delete', { id });
      return { ok: true };
    });

    // ---------- servers (manual configs) ----------
    api.get('/servers', async () => {
      const r = await pool.query('SELECT s.id, s.name, s.link, s.active, s.sort, s.source_id, sub.name AS source_name FROM servers s LEFT JOIN subscriptions sub ON sub.id = s.source_id ORDER BY s.sort, s.id');
      return { ok: true, servers: r.rows };
    });

    api.post('/servers', { schema: { body: { type: 'object', required: ['links'], properties: { links: { type: 'string', maxLength: 500_000 }, name: { type: 'string', maxLength: 120 } } } } }, async (req, reply) => {
      const b = req.body as { links: string; name?: string };
      const list = parseLinks(b.links);
      if (!list.length) return fail(reply, 400, 'bad_request', 'هیچ لینک معتبری (vless/vmess/trojan/ss) پیدا نشد');
      let added = 0;
      for (const s of list) {
        const name = list.length === 1 && b.name ? b.name : s.name;
        const r = await pool.query('INSERT INTO servers (name, link, sort) VALUES ($1,$2,(SELECT coalesce(max(sort),0)+1 FROM servers)) ON CONFLICT (link) DO NOTHING', [name, s.link]);
        added += r.rowCount ?? 0;
      }
      await audit(actor(req), 'server_add', { added, submitted: list.length });
      return { ok: true, added, duplicates: list.length - added };
    });

    api.patch('/servers/:id', { schema: { params: idParam, body: { type: 'object', additionalProperties: false, properties: { name: { type: 'string', minLength: 1, maxLength: 120 }, active: { type: 'boolean' }, sort: { type: 'integer' } } } } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const b = req.body as Record<string, unknown>;
      const sets: string[] = []; const vals: unknown[] = [id];
      for (const k of ['name', 'active', 'sort']) if (k in b) { vals.push(b[k]); sets.push(`${k} = $${vals.length}`); }
      if (!sets.length) return fail(reply, 400, 'bad_request', 'تغییری ارسال نشده');
      const r = await pool.query(`UPDATE servers SET ${sets.join(', ')} WHERE id = $1`, vals);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'سرور پیدا نشد');
      await audit(actor(req), 'server_update', { id, ...b });
      return { ok: true };
    });

    api.delete('/servers/:id', { schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const r = await pool.query('DELETE FROM servers WHERE id = $1', [id]);
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'سرور پیدا نشد');
      await audit(actor(req), 'server_delete', { id });
      return { ok: true };
    });

    // ---------- subscriptions ----------
    api.get('/subscriptions', async () => {
      const r = await pool.query('SELECT sub.*, (SELECT count(*) FROM servers s WHERE s.source_id = sub.id)::int AS servers FROM subscriptions sub ORDER BY sub.id DESC');
      return { ok: true, subscriptions: r.rows };
    });

    api.post('/subscriptions', { schema: { body: { type: 'object', required: ['name', 'url'], properties: { name: { type: 'string', minLength: 1, maxLength: 120 }, url: { type: 'string', maxLength: 2000 } } } } }, async (req, reply) => {
      const b = req.body as { name: string; url: string };
      try { await assertPublicUrl(b.url); } catch (e) { return fail(reply, 400, 'bad_url', (e as Error).message); }
      const ins = await pool.query<{ id: number }>('INSERT INTO subscriptions (name, url) VALUES ($1,$2) RETURNING id', [b.name, b.url]);
      const id = ins.rows[0].id;
      try {
        const res = await syncSubscription(id);
        await audit(actor(req), 'subscription_add', { id, ...res });
        return { ok: true, id, ...res };
      } catch (e) {
        await pool.query('DELETE FROM subscriptions WHERE id = $1', [id]);
        return fail(reply, 400, 'sub_failed', (e as Error).message);
      }
    });

    api.post('/subscriptions/:id/refresh', { schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      try { const res = await syncSubscription(id); await audit(actor(req), 'subscription_refresh', { id, ...res }); return { ok: true, ...res }; }
      catch (e) { return fail(reply, 400, 'sub_failed', (e as Error).message); }
    });

    api.delete('/subscriptions/:id', { preHandler: requireOwner, schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const r = await pool.query('DELETE FROM subscriptions WHERE id = $1', [id]);   // servers cascade
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'ساب پیدا نشد');
      await audit(actor(req), 'subscription_delete', { id });
      return { ok: true };
    });

    // ---------- app versions ----------
    api.get('/versions', async () => ({ ok: true, versions: (await pool.query('SELECT * FROM app_versions ORDER BY version_code DESC')).rows }));

    api.post('/versions', { preHandler: requireOwner, schema: { body: { type: 'object', required: ['version', 'version_code', 'download_url'], properties: {
      version: { type: 'string', maxLength: 32 }, version_code: { type: 'integer', minimum: 1 },
      download_url: { type: 'string', format: 'uri', maxLength: 500 }, notes: { type: 'string', maxLength: 2000 }, mandatory: { type: 'boolean' },
    } } } }, async (req) => {
      const b = req.body as { version: string; version_code: number; download_url: string; notes?: string; mandatory?: boolean };
      // Newest release replaces previous active ones and is forced-update by default.
      const force = b.mandatory !== false;
      await pool.query('UPDATE app_versions SET active = false, mandatory = false');
      const existing = await pool.query('SELECT id FROM app_versions WHERE version_code = $1', [b.version_code]);
      let row;
      if (existing.rowCount) {
        const u = await pool.query(
          `UPDATE app_versions SET version = $2, download_url = $3, notes = $4, mandatory = $5, active = true
             WHERE version_code = $1 RETURNING *`,
          [b.version_code, b.version, b.download_url, b.notes ?? '', force]);
        row = u.rows[0];
      } else {
        const ins = await pool.query(
          `INSERT INTO app_versions (version, version_code, download_url, notes, mandatory, active)
           VALUES ($1,$2,$3,$4,$5,true) RETURNING *`,
          [b.version, b.version_code, b.download_url, b.notes ?? '', force]);
        row = ins.rows[0];
      }
      await audit(actor(req), 'version_add', { version: b.version, mandatory: force });
      return { ok: true, version: row };
    });

    api.delete('/versions/:id', { schema: { params: idParam } }, async (req) => {
      const { id } = req.params as { id: number };
      await pool.query('DELETE FROM app_versions WHERE id = $1', [id]);
      await audit(actor(req), 'version_delete', { id });
      return { ok: true };
    });

    // ---------- logs ----------
    api.get('/logs', { schema: { querystring: { type: 'object', properties: { limit: { type: 'integer', minimum: 1, maximum: 500, default: 100 } } } } }, async (req) => {
      const { limit = 100 } = req.query as { limit?: number };
      return { ok: true, logs: (await pool.query('SELECT id, at, actor, action, detail FROM logs ORDER BY id DESC LIMIT $1', [limit])).rows };
    });
  });
}
