import type { FastifyInstance } from 'fastify';
import { audit, pool } from '../db.ts';
import { fail, requireAdmin } from '../auth.ts';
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

const idParam = { type: 'object', required: ['id'], properties: { id: { type: 'integer' } } };

export async function adminRoutes(app: FastifyInstance) {
  const actor = (req: { claims?: Record<string, unknown> }) => String(req.claims?.['usr'] ?? 'admin');

  // ---------- auth ----------
  app.post('/login', {
    config: { rateLimit: { max: 5, timeWindow: '1 minute' } },
    schema: { body: { type: 'object', required: ['username', 'password'], properties: {
      username: { type: 'string', maxLength: 64 }, password: { type: 'string', maxLength: 200 },
      otp: { type: 'string', maxLength: 16 },
    } } },
  }, async (req, reply) => {
    const b = req.body as { username: string; password: string; otp?: string };
    const r = await pool.query<{ id: number; password_hash: string; totp_enabled: boolean; totp_secret: string | null; totp_last_step: string }>(
      'SELECT id, password_hash, totp_enabled, totp_secret, totp_last_step FROM admins WHERE username = $1', [b.username]);
    const hash = r.rows[0]?.password_hash ?? 'scrypt$16384$AAAAAAAAAAAAAAAAAAAAAA==$AAAA';
    const ok = await verifyPassword(b.password, hash);
    if (!ok || !r.rowCount) { await audit(b.username, 'admin_login_failed', { ip: req.ip }); return fail(reply, 401, 'bad_credentials', 'نام کاربری یا رمز اشتباه است'); }
    const adm = r.rows[0];
    if (adm.totp_enabled && adm.totp_secret) {
      if (!b.otp) return fail(reply, 401, 'otp_required', 'کد ورود دومرحله‌ای را وارد کنید');
      const step = verifyTotp(adm.totp_secret, b.otp, Date.now(), Number(adm.totp_last_step));
      const spent = step === null ? null : await pool.query(
        'UPDATE admins SET totp_last_step = $2 WHERE id = $1 AND totp_last_step < $2', [adm.id, step]);
      if (!spent?.rowCount) { await audit(b.username, 'admin_login_bad_otp', { ip: req.ip }); return fail(reply, 401, 'bad_otp', 'کد دومرحله‌ای نادرست است'); }
    }
    await audit(b.username, 'admin_login', { ip: req.ip });
    return { ok: true, token: signJwt({ typ: 'admin', adm: r.rows[0].id, usr: b.username }, config.jwtSecret, config.adminTokenTtlSec) };
  });

  app.register(async (api) => {
    api.addHook('preHandler', requireAdmin);
    api.register(adminStoreRoutes);
    api.register(adminOpsRoutes);

    api.post('/password', { schema: { body: { type: 'object', required: ['current', 'next'], properties: { current: { type: 'string' }, next: { type: 'string', minLength: 10, maxLength: 200 } } } } }, async (req, reply) => {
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
        (SELECT count(*) FROM devices WHERE NOT revoked)::int AS devices,
        (SELECT count(*) FROM devices WHERE NOT revoked AND last_seen > now() - interval '24 hours')::int AS devices_24h,
        (SELECT count(*) FROM servers WHERE active)::int AS servers,
        (SELECT count(*) FROM subscriptions)::int AS subscriptions,
        (SELECT count(*) FROM orders WHERE status='pending')::int AS pending_orders`);
      return { ok: true, ...r.rows[0] };
    });

    // ---------- licenses ----------
    api.get('/licenses', { schema: { querystring: { type: 'object', properties: { q: { type: 'string', maxLength: 64 }, limit: { type: 'integer', minimum: 1, maximum: 200, default: 100 }, offset: { type: 'integer', minimum: 0, default: 0 } } } } }, async (req) => {
      const { q = '', limit = 100, offset = 0 } = req.query as { q?: string; limit?: number; offset?: number };
      const like = `%${q.replace(/[%_\\]/g, '\\$&')}%`;
      const r = await pool.query(
        `SELECT l.*, (SELECT count(*) FROM devices d WHERE d.license_id = l.id AND NOT d.revoked)::int AS devices_used,
                count(*) OVER()::int AS total
           FROM licenses l WHERE $1 = '' OR l.key ILIKE $2 OR l.label ILIKE $2 OR l.note ILIKE $2
          ORDER BY l.id DESC LIMIT $3 OFFSET $4`, [q, like, limit, offset]);
      return { ok: true, total: r.rows[0]?.total ?? 0, licenses: r.rows.map(({ total, ...x }) => x) };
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
      label: { type: 'string', maxLength: 120 }, note: { type: 'string', maxLength: 500 },
      max_devices: { type: 'integer', minimum: 1, maximum: 1000 },
      status: { enum: ['active', 'revoked'] },
      extend_days: { type: 'integer', minimum: -3650, maximum: 3650 },
      expires_at: { type: ['string', 'null'], format: 'date-time' },
    } } } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const b = req.body as Record<string, unknown>;
      const sets: string[] = []; const vals: unknown[] = [id];
      const add = (col: string, v: unknown) => { vals.push(v); sets.push(`${col} = $${vals.length}`); };
      for (const k of ['label', 'note', 'max_devices', 'status']) if (k in b) add(k, b[k]);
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

    api.delete('/subscriptions/:id', { schema: { params: idParam } }, async (req, reply) => {
      const { id } = req.params as { id: number };
      const r = await pool.query('DELETE FROM subscriptions WHERE id = $1', [id]);   // servers cascade
      if (!r.rowCount) return fail(reply, 404, 'not_found', 'ساب پیدا نشد');
      await audit(actor(req), 'subscription_delete', { id });
      return { ok: true };
    });

    // ---------- app versions ----------
    api.get('/versions', async () => ({ ok: true, versions: (await pool.query('SELECT * FROM app_versions ORDER BY version_code DESC')).rows }));

    api.post('/versions', { schema: { body: { type: 'object', required: ['version', 'version_code', 'download_url'], properties: {
      version: { type: 'string', maxLength: 32 }, version_code: { type: 'integer', minimum: 1 },
      download_url: { type: 'string', format: 'uri', maxLength: 500 }, notes: { type: 'string', maxLength: 2000 }, mandatory: { type: 'boolean' },
    } } } }, async (req) => {
      const b = req.body as { version: string; version_code: number; download_url: string; notes?: string; mandatory?: boolean };
      const r = await pool.query('INSERT INTO app_versions (version, version_code, download_url, notes, mandatory) VALUES ($1,$2,$3,$4,$5) RETURNING *',
        [b.version, b.version_code, b.download_url, b.notes ?? '', b.mandatory ?? false]);
      await audit(actor(req), 'version_add', { version: b.version });
      return { ok: true, version: r.rows[0] };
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
