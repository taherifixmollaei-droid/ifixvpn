import type { FastifyInstance } from 'fastify';
import { audit, pool } from '../db.ts';
import { fail } from '../auth.ts';
import { SETTING_KEYS, expireOld, fulfill, getSettings } from '../lib/orders.ts';

const idParam = { type: 'object', required: ['id'], properties: { id: { type: 'integer' } } };
const actor = (req: { claims?: Record<string, unknown> }) => String(req.claims?.['usr'] ?? 'admin');

const planBody = {
  name: { type: 'string', minLength: 1, maxLength: 80 },
  description: { type: 'string', maxLength: 300 },
  price: { type: 'integer', minimum: 0, maximum: 1_000_000_000 },
  duration_days: { type: 'integer', minimum: 1, maximum: 3650 },
  max_devices: { type: 'integer', minimum: 1, maximum: 1000 },
  badge: { type: 'string', maxLength: 30 },
  active: { type: 'boolean' },
  sort: { type: 'integer' },
};

const SETTING_RULES: Record<(typeof SETTING_KEYS)[number], { max: number; re?: RegExp; msg?: string }> = {
  store_name: { max: 60 },
  support_url: { max: 300, re: /^(https:\/\/|tg:\/\/|mailto:)\S+$/, msg: 'لینک پشتیبانی باید با https:// یا tg:// شروع شود' },
  card_number: { max: 32, re: /^[0-9 \-]+$/, msg: 'شماره کارت فقط عدد باشد' },
  card_owner: { max: 80 },
  card_bank: { max: 40 },
  payment_note: { max: 300 },
  telegram_bot_token: { max: 120 },
  telegram_admin_chat_id: { max: 40 },
};

/** Registered inside the authenticated admin scope (hooks are inherited). */
export async function adminStoreRoutes(api: FastifyInstance) {
  // ---------- plans ----------
  api.get('/plans', async () => ({ ok: true, plans: (await pool.query('SELECT id, name, description, price::float8 AS price, duration_days, max_devices, badge, active, sort FROM plans ORDER BY sort, price, id')).rows }));

  api.post('/plans', { schema: { body: { type: 'object', required: ['name', 'price', 'duration_days'], additionalProperties: false, properties: planBody } } }, async (req) => {
    const b = req.body as Record<string, unknown>;
    const r = await pool.query(
      `INSERT INTO plans (name, description, price, duration_days, max_devices, badge, active, sort)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8) RETURNING id`,
      [b.name, b.description ?? '', b.price, b.duration_days, b.max_devices ?? 1, b.badge ?? '', b.active ?? true, b.sort ?? 0]);
    await audit(actor(req), 'plan_create', { id: r.rows[0].id, name: b.name });
    return { ok: true, id: r.rows[0].id };
  });

  api.patch('/plans/:id', { schema: { params: idParam, body: { type: 'object', additionalProperties: false, properties: planBody } } }, async (req, reply) => {
    const { id } = req.params as { id: number };
    const b = req.body as Record<string, unknown>;
    const sets: string[] = []; const vals: unknown[] = [id];
    for (const k of Object.keys(planBody)) if (k in b) { vals.push(b[k]); sets.push(`${k} = $${vals.length}`); }
    if (!sets.length) return fail(reply, 400, 'bad_request', 'تغییری ارسال نشده');
    const r = await pool.query(`UPDATE plans SET ${sets.join(', ')} WHERE id = $1`, vals);
    if (!r.rowCount) return fail(reply, 404, 'not_found', 'پلن پیدا نشد');
    await audit(actor(req), 'plan_update', { id, ...b });
    return { ok: true };
  });

  api.delete('/plans/:id', { schema: { params: idParam } }, async (req, reply) => {
    const { id } = req.params as { id: number };
    const r = await pool.query('DELETE FROM plans WHERE id = $1', [id]);   // orders keep their snapshot
    if (!r.rowCount) return fail(reply, 404, 'not_found', 'پلن پیدا نشد');
    await audit(actor(req), 'plan_delete', { id });
    return { ok: true };
  });

  // ---------- orders ----------
  api.get('/orders', { schema: { querystring: { type: 'object', properties: {
    status: { enum: ['pending', 'paid', 'rejected', 'expired'] }, limit: { type: 'integer', minimum: 1, maximum: 200, default: 100 },
  } } } }, async (req) => {
    await expireOld();
    const { status, limit = 100 } = req.query as { status?: string; limit?: number };
    const r = await pool.query(
      `SELECT o.id, o.plan_name, o.amount::float8 AS amount, o.duration_days, o.max_devices, o.contact, o.method, o.status, o.tracking, o.ref_id,
              o.renew_license_id IS NOT NULL AS renewal, o.created_at, o.paid_at, l.key AS license_key
         FROM orders o LEFT JOIN licenses l ON l.id = COALESCE(o.license_id, o.renew_license_id)
        WHERE $1::text IS NULL OR o.status = $1 ORDER BY o.id DESC LIMIT $2`, [status ?? null, limit]);
    return { ok: true, orders: r.rows };
  });

  api.post('/orders/:id/approve', { schema: { params: idParam } }, async (req, reply) => {
    const { id } = req.params as { id: number };
    const f = await fulfill(id);
    const msg: Record<string, [number, string]> = {
      not_found: [404, 'سفارش پیدا نشد'],
      bad_status: [409, 'این سفارش رد شده است'],
      license_missing: [409, 'لایسنس مورد تمدید حذف شده است'],
      license_revoked: [409, 'لایسنس مورد تمدید باطل شده؛ ابتدا آن را فعال کنید'],
    };
    if (msg[f.code]) return fail(reply, msg[f.code][0], f.code, msg[f.code][1]);
    await audit(actor(req), 'order_approve', { id, code: f.code });
    return { ok: true, license_key: f.license_key, already_paid: f.code === 'already_paid' };
  });

  api.post('/orders/:id/reject', { schema: { params: idParam, body: { type: 'object', properties: { reason: { type: 'string', maxLength: 300 } } } } }, async (req, reply) => {
    const { id } = req.params as { id: number };
    const reason = String((req.body as { reason?: string })?.reason ?? '').trim();
    const r = await pool.query("UPDATE orders SET status = 'rejected', reject_reason = $2 WHERE id = $1 AND status IN ('pending','expired')", [id, reason]);
    if (!r.rowCount) return fail(reply, 409, 'bad_status', 'فقط سفارش‌های پرداخت‌نشده قابل رد هستند');
    await audit(actor(req), 'order_reject', { id, reason });
    return { ok: true };
  });

  api.patch('/orders/:id/note', { schema: { params: idParam, body: { type: 'object', required: ['note'], properties: { note: { type: 'string', maxLength: 500 } } } } }, async (req, reply) => {
    const { id } = req.params as { id: number };
    const note = String((req.body as { note: string }).note ?? '').trim();
    const r = await pool.query('UPDATE orders SET admin_note = $2 WHERE id = $1 RETURNING id', [id, note]);
    if (!r.rowCount) return fail(reply, 404, 'not_found', 'سفارش پیدا نشد');
    await audit(actor(req), 'order_note', { id });
    return { ok: true };
  });

  // ---------- settings ----------
  api.get('/settings', async () => ({ ok: true, settings: await getSettings() }));

  api.put('/settings', { schema: { body: { type: 'object', additionalProperties: false, properties: Object.fromEntries(SETTING_KEYS.map((k) => [k, { type: 'string' }])) } } }, async (req, reply) => {
    const b = req.body as Record<string, string>;
    for (const [k, raw] of Object.entries(b)) {
      const rule = SETTING_RULES[k as keyof typeof SETTING_RULES];
      const v = raw.trim();
      if (v.length > rule.max || (v && rule.re && !rule.re.test(v))) return fail(reply, 400, 'bad_request', rule.msg ?? `مقدار «${k}» نامعتبر است`);
    }
    for (const [k, raw] of Object.entries(b)) {
      await pool.query('INSERT INTO settings (key, value) VALUES ($1,$2) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value', [k, raw.trim()]);
    }
    await audit(actor(req), 'settings_update', { keys: Object.keys(b) });
    return { ok: true };
  });
}
