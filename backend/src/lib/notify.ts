import { config } from '../config.ts';

/**
 * Best-effort Telegram message to the admin chat. Never throws and never blocks the request for long:
 * a notification failure must not break a payment or an order.
 */
export function notifyAdmin(text: string): void {
  if (!config.telegramToken || !config.telegramChat) return;
  void fetch(`https://api.telegram.org/bot${config.telegramToken}/sendMessage`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ chat_id: config.telegramChat, text: text.slice(0, 3500), disable_web_page_preview: true }),
    signal: AbortSignal.timeout(5000),
  }).catch(() => { /* ignore */ });
}

const toman = (n: number) => new Intl.NumberFormat('fa-IR').format(n);
export const orderLine = (o: { id: number; plan_name: string; amount: number; contact: string; method: string }) =>
  `سفارش #${o.id} · ${o.plan_name} · ${toman(o.amount)} تومان · ${o.method === 'card' ? 'کارت‌به‌کارت' : 'درگاه'}\nتماس: ${o.contact}`;
