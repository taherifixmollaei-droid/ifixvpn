import type { FastifyInstance } from 'fastify';
import { audit, pool } from '../db.ts';
import { fail } from '../auth.ts';
import { config } from '../config.ts';
import { LICENSE_KEY_RE, normalizeLicenseKey } from '../lib/licensekey.ts';
import { notifyAdmin, orderLine } from '../lib/notify.ts';
import {
  baseUrl, expireOld, fulfill, getSettings, newPublicId,
  zarinpalRequest, zarinpalStartUrl, zarinpalVerify,
} from '../lib/orders.ts';

interface OrderRow {
  id: number; public_id: string; plan_name: string; amount: number; duration_days: number; max_devices: number;
  method: 'card' | 'zarinpal'; status: string; tracking: string; authority: string; renew_license_id: number | null;
  created_at: Date; paid_at: Date | null; license_key: string | null; license_expires_at: Date | null;
}

const ORDER_SELECT = `SELECT o.id, o.public_id, o.plan_name, o.amount::float8 AS amount, o.duration_days, o.max_devices, o.method, o.status,
  o.tracking, o.authority, o.renew_license_id, o.created_at, o.paid_at, l.key AS license_key, l.expires_at AS license_expires_at
  FROM orders o LEFT JOIN licenses l ON l.id = o.license_id`;

function publicOrder(o: OrderRow) {
  return {
    id: o.public_id, status: o.status, plan_name: o.plan_name, amount: o.amount, duration_days: o.duration_days,
    max_devices: o.max_devices, method: o.method, renewal: o.renew_license_id !== null, receipt_sent: o.tracking !== '',
    created_at: o.created_at, paid_at: o.paid_at,
    // the key is only ever revealed for a paid order, to whoever holds its unguessable id
    license_key: o.status === 'paid' ? o.license_key : null,
    license_expires_at: o.status === 'paid' ? o.license_expires_at : null,
  };
}

export async function storeRoutes(app: FastifyInstance) {
  // Public data for the website: plans, enabled payment methods, latest app download.
  app.get('/store/plans', { config: { rateLimit: { max: 60, timeWindow: '1 minute' } } }, async () => {
    const s = await getSettings();
    const plans = await pool.query(
      `SELECT id, name, description, price::float8 AS price, duration_days, max_devices, badge
         FROM plans WHERE active AND price > 0 ORDER BY sort, price, id`);
    const v = await pool.query('SELECT version, download_url FROM app_versions WHERE active ORDER BY version_code DESC LIMIT 1');
    const methods = [s.card_number ? 'card' : null, config.zarinpalMerchant ? 'zarinpal' : null].filter(Boolean);
    const sc = await pool.query<{ n: number }>('SELECT count(*)::int AS n FROM servers WHERE active');
    return {
      ok: true,
      store: { name: s.store_name, support_url: s.support_url, methods },
      plans: plans.rows,
      app: v.rows[0] ?? null,
      servers_active: sc.rows[0]?.n ?? 0,
    };
  });

  app.post('/store/orders', {
    config: { rateLimit: { max: 10, timeWindow: '1 minute' } },
    schema: { body: { type: 'object', required: ['plan_id', 'contact', 'method'], properties: {
      plan_id: { type: 'integer' },
      contact: { type: 'string', minLength: 3, maxLength: 64 },
      method: { enum: ['card', 'zarinpal'] },
      renew_key: { type: 'string', maxLength: 64 },
    } } },
  }, async (req, reply) => {
    const b = req.body as { plan_id: number; contact: string; method: 'card' | 'zarinpal'; renew_key?: string };
    await expireOld();

    const s = await getSettings();
    if (b.method === 'card' && !s.card_number) return fail(reply, 400, 'method_unavailable', 'این روش پرداخت فعال نیست');
    if (b.method === 'zarinpal' && !config.zarinpalMerchant) return fail(reply, 400, 'method_unavailable', 'این روش پرداخت فعال نیست');

    const plan = await pool.query<{ id: number; name: string; price: number; duration_days: number; max_devices: number }>(
      'SELECT id, name, price::float8 AS price, duration_days, max_devices FROM plans WHERE id = $1 AND active AND price > 0', [b.plan_id]);
    if (!plan.rowCount) return fail(reply, 404, 'plan_not_found', 'پلن پیدا نشد');
    const p = plan.rows[0];

    let renewId: number | null = null;
    if (b.renew_key) {
      const key = normalizeLicenseKey(b.renew_key);
      const lic = LICENSE_KEY_RE.test(key) ? await pool.query<{ id: number; status: string }>('SELECT id, status FROM licenses WHERE key = $1', [key]) : null;
      if (!lic?.rowCount) return fail(reply, 404, 'invalid_license', 'کد لایسنس برای تمدید پیدا نشد');
      if (lic.rows[0].status !== 'active') return fail(reply, 403, 'revoked', 'این لایسنس غیرفعال شده و قابل تمدید نیست');
      renewId = lic.rows[0].id;
    }

    const publicId = newPublicId();
    const ins = await pool.query<{ id: number }>(
      `INSERT INTO orders (public_id, plan_id, plan_name, amount, duration_days, max_devices, contact, renew_license_id, method)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9) RETURNING id`,
      [publicId, p.id, p.name, p.price, p.duration_days, p.max_devices, b.contact.trim(), renewId, b.method]);
    const orderId = ins.rows[0].id;
    await audit('customer', 'order_create', { order: orderId, plan: p.id, method: b.method, renew: renewId !== null, ip: req.ip });
    notifyAdmin(`🛒 سفارش جدید\n${orderLine({ id: orderId, plan_name: p.name, amount: p.price, contact: b.contact.trim(), method: b.method })}${renewId !== null ? '\n(تمدید لایسنس موجود)' : ''}`);

    if (b.method === 'card') {
      return {
        ok: true, order_id: publicId,
        payment: { method: 'card', amount: p.price, card_number: s.card_number, card_owner: s.card_owner, card_bank: s.card_bank, note: s.payment_note },
      };
    }

    try {
      const callback = `${baseUrl(req)}/api/v1/store/zarinpal/callback?order=${encodeURIComponent(publicId)}`;
      const authority = await zarinpalRequest(p.price, `${p.name} - ${s.store_name || 'IFIXVPN'}`, callback);
      await pool.query('UPDATE orders SET authority = $2 WHERE id = $1', [orderId, authority]);
      return { ok: true, order_id: publicId, payment: { method: 'zarinpal', amount: p.price, pay_url: zarinpalStartUrl(authority) } };
    } catch (e) {
      await pool.query("UPDATE orders SET status = 'expired' WHERE id = $1", [orderId]);
      app.log.warn({ err: String(e) }, 'zarinpal request failed');
      return fail(reply, 502, 'gateway_error', 'اتصال به درگاه پرداخت برقرار نشد، دوباره تلاش کنید');
    }
  });

  // Customer reports the card-to-card reference so the admin can match it with the bank statement.
  app.post('/store/orders/:pid/receipt', {
    config: { rateLimit: { max: 10, timeWindow: '1 minute' } },
    schema: {
      params: { type: 'object', required: ['pid'], properties: { pid: { type: 'string', maxLength: 32 } } },
      body: { type: 'object', required: ['tracking'], properties: { tracking: { type: 'string', minLength: 4, maxLength: 40 } } },
    },
  }, async (req, reply) => {
    const { pid } = req.params as { pid: string };
    const { tracking } = req.body as { tracking: string };
    const r = await pool.query("UPDATE orders SET tracking = $2 WHERE public_id = $1 AND status IN ('pending','expired') AND method = 'card'", [pid, tracking.trim()]);
    if (!r.rowCount) return fail(reply, 404, 'not_found', 'سفارش پیدا نشد یا دیگر قابل ویرایش نیست');
    await audit('customer', 'order_receipt', { public_id: pid });
    notifyAdmin(`🧾 رسید پرداخت ثبت شد — سفارش ${pid}\nکد پیگیری: ${tracking.trim()}\nبرای تأیید، با صورت‌حساب بانک تطبیق دهید.`);
    return { ok: true };
  });

  app.get('/store/orders/:pid', {
    config: { rateLimit: { max: 60, timeWindow: '1 minute' } },
    schema: { params: { type: 'object', required: ['pid'], properties: { pid: { type: 'string', maxLength: 32 } } } },
  }, async (req, reply) => {
    const { pid } = req.params as { pid: string };
    await expireOld();
    const r = await pool.query<OrderRow>(`${ORDER_SELECT} WHERE o.public_id = $1`, [pid]);
    if (!r.rowCount) return fail(reply, 404, 'not_found', 'سفارش پیدا نشد');
    return { ok: true, order: publicOrder(r.rows[0]) };
  });

  // Zarinpal sends the customer back here; money is only trusted after the server-side verify call.
  app.get('/store/zarinpal/callback', {
    config: { rateLimit: { max: 30, timeWindow: '1 minute' } },
    schema: { querystring: { type: 'object', properties: {
      order: { type: 'string', maxLength: 32 }, Authority: { type: 'string', maxLength: 64 }, Status: { type: 'string', maxLength: 8 },
    } } },
  }, async (req, reply) => {
    const q = req.query as { order?: string; Authority?: string; Status?: string };
    const back = (pid?: string) => reply.redirect(pid ? `/?order=${encodeURIComponent(pid)}` : '/');
    if (!q.order) return back();
    const r = await pool.query<OrderRow>(`${ORDER_SELECT} WHERE o.public_id = $1 AND o.method = 'zarinpal'`, [q.order]);
    if (!r.rowCount) return back();
    const o = r.rows[0];
    if (o.status === 'paid' || q.Status !== 'OK' || !q.Authority || q.Authority !== o.authority) return back(q.order);
    try {
      const v = await zarinpalVerify(o.amount, o.authority);
      if (v.ok) {
        await pool.query('UPDATE orders SET ref_id = $2 WHERE id = $1', [o.id, v.refId]);
        const f = await fulfill(o.id);
        await audit('gateway', 'order_paid', { order: o.id, code: f.code, ref: v.refId });
        notifyAdmin(`✅ پرداخت آنلاین تأیید شد\nسفارش #${o.id} · ${o.plan_name} · ${new Intl.NumberFormat('fa-IR').format(o.amount)} تومان\nمرجع: ${v.refId} — لایسنس ساخته شد.`);
      }
    } catch (e) {
      app.log.error({ err: String(e), order: o.id }, 'zarinpal verify failed');
    }
    return back(q.order);
  });


  /** Public license status for account portal (no secrets beyond what key holder knows). */

  app.get('/store/status', { config: { rateLimit: { max: 60, timeWindow: '1 minute' } } }, async () => {
    const servers = await pool.query<{ n: number }>('SELECT count(*)::int AS n FROM servers WHERE active');
    const healthy = await pool.query<{ n: number }>(
      `SELECT count(*)::int AS n FROM servers WHERE active AND (fail_streak = 0 OR last_ok_at > now() - interval '6 hours')`);
    const v = await pool.query('SELECT version, download_url FROM app_versions WHERE active ORDER BY version_code DESC LIMIT 1');
    const n = servers.rows[0]?.n ?? 0;
    return {
      ok: true,
      servers_active: n,
      servers_healthy: healthy.rows[0]?.n ?? 0,
      degraded: n === 0,
      app: v.rows[0] ?? null,
      ts: new Date().toISOString(),
    };
  });

  app.get('/store/license/status', {
    config: { rateLimit: { max: 20, timeWindow: '1 minute' } },
    schema: { querystring: { type: 'object', required: ['key'], properties: { key: { type: 'string', maxLength: 64 } } } },
  }, async (req, reply) => {
    const raw = String((req.query as { key?: string }).key || '');
    const key = normalizeLicenseKey(raw);
    if (!LICENSE_KEY_RE.test(key)) return fail(reply, 404, 'invalid_license', 'کد لایسنس نامعتبر است');
    const r = await pool.query<{
      status: string; expires_at: Date | null; max_devices: number; label: string;
      first_activated_at: Date | null; duration_days: number | null;
    }>(
      `SELECT status, expires_at, max_devices, label, first_activated_at, duration_days
         FROM licenses WHERE key = $1`, [key]);
    if (!r.rowCount) return fail(reply, 404, 'invalid_license', 'کد لایسنس پیدا نشد');
    const lic = r.rows[0];
    const used = await pool.query<{ n: number }>(
      'SELECT count(*)::int AS n FROM devices WHERE license_id = (SELECT id FROM licenses WHERE key = $1) AND NOT revoked',
      [key]);
    const now = Date.now();
    let days_left: number | null = null;
    let expired = false;
    if (lic.expires_at) {
      const end = new Date(lic.expires_at).getTime();
      days_left = Math.ceil((end - now) / 86400000);
      expired = end < now;
    }
    const active = lic.status === 'active' && !expired;
    return {
      ok: true,
      license: {
        status: lic.status === 'revoked' ? 'revoked' : expired ? 'expired' : 'active',
        label: lic.label || '',
        max_devices: lic.max_devices,
        devices_used: used.rows[0]?.n ?? 0,
        expires_at: lic.expires_at,
        days_left,
        active,
      },
    };
  });

  // Tells the app where to send people who need to buy or renew.
  app.get('/app/config', async (req) => {
    const s = await getSettings();
    return { ok: true, store_url: baseUrl(req) + '/', support_url: s.support_url };
  });
}
