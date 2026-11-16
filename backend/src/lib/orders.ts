import { randomBytes } from 'node:crypto';
import { pool } from '../db.ts';
import { config } from '../config.ts';
import { generateLicenseKey } from './licensekey.ts';

export const SETTING_KEYS = ['store_name', 'support_url', 'card_number', 'card_owner', 'card_bank', 'payment_note', 'telegram_bot_token', 'telegram_admin_chat_id'] as const;
export type SettingKey = (typeof SETTING_KEYS)[number];

export async function getSettings(): Promise<Record<SettingKey, string>> {
  const r = await pool.query<{ key: string; value: string }>('SELECT key, value FROM settings');
  const out = Object.fromEntries(SETTING_KEYS.map((k) => [k, ''])) as Record<SettingKey, string>;
  for (const row of r.rows) if ((SETTING_KEYS as readonly string[]).includes(row.key)) out[row.key as SettingKey] = row.value;
  return out;
}

/** 80 random bits, URL safe: the only thing a customer needs to look up their own order. */
export const newPublicId = () => randomBytes(10).toString('base64url');

export interface Fulfilled { code: string; license_key: string | null; license_id: number | null; expires_at: Date | null }

/** Marks the order paid and creates / extends the license inside one DB transaction (idempotent). */
export async function fulfill(orderId: number): Promise<Fulfilled> {
  for (let i = 0; i < 5; i++) {
    try {
      const r = await pool.query<Fulfilled>('SELECT * FROM ifix_fulfill_order($1,$2)', [orderId, generateLicenseKey()]);
      return r.rows[0];
    } catch (e) {
      if ((e as { code?: string }).code === '23505') continue;   // license key collision: draw another
      throw e;
    }
  }
  throw new Error('could not allocate a unique license key');
}

/** Orders nobody paid for within a day stop being payable. Orders with a receipt are kept for the admin to decide. */
export async function expireOld(): Promise<void> {
  await pool.query("UPDATE orders SET status = 'expired' WHERE status = 'pending' AND tracking = '' AND created_at < now() - interval '24 hours'");
}

export const baseUrl = (req: { protocol: string; hostname: string }) =>
  (config.publicUrl || `${req.protocol}://${req.hostname}`).replace(/\/+$/, '');

// ---------- Zarinpal (optional; enabled by ZARINPAL_MERCHANT_ID) ----------
const ZP = 'https://payment.zarinpal.com/pg/v4/payment';
const toRial = (toman: number) => Math.round(toman) * 10;

async function zpPost(path: string, body: Record<string, unknown>): Promise<{ data?: Record<string, unknown>; errors?: unknown }> {
  const res = await fetch(`${ZP}/${path}`, {
    method: 'POST',
    headers: { 'content-type': 'application/json', accept: 'application/json' },
    body: JSON.stringify({ merchant_id: config.zarinpalMerchant, ...body }),
    signal: AbortSignal.timeout(15_000),
  });
  return (await res.json().catch(() => ({}))) as { data?: Record<string, unknown>; errors?: unknown };
}

export async function zarinpalRequest(amountToman: number, description: string, callbackUrl: string): Promise<string> {
  const r = await zpPost('request.json', { amount: toRial(amountToman), description, callback_url: callbackUrl });
  const authority = r.data?.code === 100 ? String(r.data.authority ?? '') : '';
  if (!authority) throw new Error('gateway refused the request');
  return authority;
}

export const zarinpalStartUrl = (authority: string) => `https://payment.zarinpal.com/pg/StartPay/${encodeURIComponent(authority)}`;

export async function zarinpalVerify(amountToman: number, authority: string): Promise<{ ok: boolean; refId: string }> {
  const r = await zpPost('verify.json', { amount: toRial(amountToman), authority });
  const code = Number(r.data?.code);
  return { ok: code === 100 || code === 101, refId: String(r.data?.ref_id ?? '') };
}
