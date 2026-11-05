'use strict';
// IFIXVPN storefront. No innerHTML with server data anywhere: everything goes through textContent (XSS-safe).

const $ = (s) => document.querySelector(s);

function h(tag, attrs = {}, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (v === true) el.setAttribute(k, '');
    else if (v !== false && v != null) el.setAttribute(k, v);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
}

const fa = (n) => Number(n).toLocaleString('fa-IR');
const money = (n) => fa(n) + ' تومان';
const durLabel = (d) => (d === 365 ? 'یک ساله' : d === 30 ? 'یک ماهه' : d % 30 === 0 && d < 360 ? `${fa(d / 30)} ماهه` : `${fa(d)} روزه`);
const fmtDay = (s) => new Date(s).toLocaleDateString('fa-IR', { year: 'numeric', month: 'long', day: 'numeric' });
const safeLink = (u, schemes) => typeof u === 'string' && schemes.some((s) => u.startsWith(s));

function normalizeKey(raw) {
  return raw.toUpperCase().replace(/[^A-Z0-9]/g, '').replace(/(.{4})(?=.)/g, '$1-');
}
const KEY_RE = /^[A-Z0-9]{4}(-[A-Z0-9]{4}){3}$/;

const API_BASE = (window.IFIX_API_BASE || "https://mobile.kanganifix.com/api/v1").replace(/\/+$/, "");

async function api(method, path, body) {
  let res;
  try {
    res = await fetch(API_BASE + path, {
      method,
      headers: body ? { 'content-type': 'application/json' } : undefined,
      body: body ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new Error('ارتباط با سرور برقرار نشد');
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.message || 'خطا در ارتباط با سرور');
  return data;
}

function toast(msg) {
  const t = $('#toast');
  t.textContent = msg; t.classList.remove('hidden');
  clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.add('hidden'), 2600);
}

async function copy(text) {
  try { await navigator.clipboard.writeText(text); }
  catch { const t = h('textarea'); t.value = text; document.body.append(t); t.select(); document.execCommand('copy'); t.remove(); }
  toast('کپی شد');
}

const store = { info: { name: '', support_url: '', methods: [] }, plans: [], app: null, renew: false };

const lastOrder = () => { try { return localStorage.getItem('ifix_last_order') || ''; } catch { return ''; } };
const rememberOrder = (id) => { try { localStorage.setItem('ifix_last_order', id); } catch { /* private mode */ } };

// ---------- page ----------
function renderChrome() {
  const name = store.info.name || 'IFIXVPN';
  $('#brandName').textContent = name; $('#footName').textContent = name;
  document.title = `${name} | خرید و تمدید لایسنس`;
  const sup = $('#supportLink');
  if (safeLink(store.info.support_url, ['https://', 'tg://', 'mailto:'])) { sup.href = store.info.support_url; sup.classList.remove('hidden'); }
  const app = store.app;
  if (app && safeLink(app.download_url, ['https://'])) {
    $('#dlInfo').textContent = `نسخه ${app.version} برای اندروید`;
    const b = $('#dlBtn'); b.href = app.download_url; b.textContent = `دانلود نسخه ${app.version}`; b.classList.remove('hidden');
    $('#heroDownload').href = app.download_url;
  }
}

function renderPlans() {
  const box = $('#plansBox');
  if (!store.plans.length) { box.replaceChildren(h('p', { class: 'muted' }, 'در حال حاضر پلنی برای فروش فعال نیست. بعداً سر بزنید یا با پشتیبانی تماس بگیرید.')); return; }
  box.replaceChildren(...store.plans.map((p) => h('article', { class: 'plan' + (p.badge ? ' hot' : '') },
    p.badge ? h('span', { class: 'badge' }, p.badge) : null,
    h('div', { class: 'name' }, p.name),
    h('div', { class: 'price' }, fa(p.price), h('small', {}, 'تومان')),
    h('ul', {},
      h('li', {}, durLabel(p.duration_days)),
      h('li', {}, `${fa(p.max_devices)} دستگاه همزمان`),
      p.description ? h('li', {}, p.description) : null),
    h('button', { type: 'button', class: 'btn primary', onclick: () => startCheckout(p) }, store.renew ? 'تمدید با این پلن' : 'خرید این پلن'))));
}

function setMode(renew) {
  store.renew = renew;
  $('#modeNew').classList.toggle('on', !renew); $('#modeRenew').classList.toggle('on', renew);
  $('#modeNew').setAttribute('aria-pressed', String(!renew)); $('#modeRenew').setAttribute('aria-pressed', String(renew));
  $('#renewBox').classList.toggle('hidden', !renew);
  renderPlans();
}

// ---------- checkout ----------
const checkout = () => $('#checkout');

function startCheckout(plan) {
  let renewKey = '';
  if (store.renew) {
    renewKey = normalizeKey($('#renewKey').value);
    if (!KEY_RE.test(renewKey)) { toast('کد لایسنس فعلی را کامل وارد کنید'); $('#renewKey').focus(); return; }
  }
  const methods = store.info.methods;
  const err = h('p', { class: 'err', role: 'alert' });
  const contact = h('input', { name: 'contact', required: true, minlength: 3, maxlength: 64, autocomplete: 'off', placeholder: 'مثلاً @username یا 09123456789' });
  const submit = h('button', { class: 'btn primary', type: 'submit' }, 'ادامه و پرداخت');
  const methodRows = methods.map((m, i) => h('label', { class: 'method' },
    h('input', { type: 'radio', name: 'method', value: m, checked: i === 0 }),
    h('span', {}, m === 'card' ? 'کارت‌به‌کارت' : 'پرداخت آنلاین',
      h('small', {}, m === 'card' ? 'بعد از واریز، کد پیگیری را ثبت می‌کنید' : 'انتقال به درگاه امن و دریافت خودکار کد'))));

  const form = h('form', { onsubmit: async (e) => {
    e.preventDefault(); err.textContent = ''; submit.disabled = true;
    try {
      const method = new FormData(e.target).get('method');
      const r = await api('POST', '/store/orders', { plan_id: plan.id, contact: contact.value.trim(), method, renew_key: renewKey || undefined });
      rememberOrder(r.order_id);
      if (r.payment.method === 'zarinpal') {
        if (!safeLink(r.payment.pay_url, ['https://payment.zarinpal.com/'])) throw new Error('آدرس درگاه نامعتبر است');
        location.href = r.payment.pay_url; return;
      }
      showCardPayment(r);
    } catch (ex) { err.textContent = ex.message; submit.disabled = false; }
  } },
    h('h3', { id: 'coTitle' }, store.renew ? 'تمدید لایسنس' : 'تکمیل خرید'),
    h('p', { class: 'muted' }, `${plan.name} · ${durLabel(plan.duration_days)} · ${fa(plan.max_devices)} دستگاه`),
    h('div', { class: 'sum' }, h('span', {}, 'مبلغ قابل پرداخت'), h('span', {}, money(plan.price))),
    renewKey ? h('div', { class: 'kv' }, h('span', {}, 'لایسنس مورد تمدید'), h('b', {}, renewKey)) : null,
    methods.length ? [
      h('label', { class: 'field' }, 'راه تماس با شما (تلگرام یا شماره موبایل)', contact),
      h('div', { class: 'field' }, 'روش پرداخت', h('div', { class: 'methods' }, methodRows)),
      err, h('div', { class: 'actions' }, submit)]
      : h('p', { class: 'err' }, 'در حال حاضر روش پرداختی فعال نیست. با پشتیبانی تماس بگیرید.'));
  $('#coBody').replaceChildren(form);
  if (!checkout().open) checkout().showModal();
  contact.focus();
}

function showCardPayment(r) {
  const p = r.payment;
  const err = h('p', { class: 'err', role: 'alert' });
  const tracking = h('input', { name: 'tracking', required: true, minlength: 4, maxlength: 40, dir: 'ltr', autocomplete: 'off', placeholder: 'کد پیگیری / شماره مرجع تراکنش' });
  const row = (label, value, copyText, fa_) => h('div', { class: 'kv' }, h('span', {}, label), h('b', { class: fa_ ? 'fa' : '' }, value),
    copyText ? h('button', { type: 'button', class: 'copy', onclick: () => copy(copyText) }, 'کپی') : null);
  $('#coBody').replaceChildren(
    h('h3', { id: 'coTitle' }, 'پرداخت کارت‌به‌کارت'),
    h('p', { class: 'muted' }, 'مبلغ دقیق را به کارت زیر واریز کنید، سپس کد پیگیری را ثبت کنید.'),
    h('div', { class: 'pay' },
      row('مبلغ', money(p.amount), String(p.amount), true),
      row('شماره کارت', p.card_number, p.card_number.replace(/\D/g, '')),
      p.card_owner ? row('به نام', p.card_owner, '', true) : null,
      p.card_bank ? row('بانک', p.card_bank, '', true) : null,
      p.note ? h('p', { class: 'hint' }, p.note) : null),
    h('div', { class: 'kv' }, h('span', {}, 'کد پیگیری سفارش (نگه دارید)'), h('b', {}, r.order_id), h('button', { type: 'button', class: 'copy', onclick: () => copy(r.order_id) }, 'کپی')),
    h('form', { onsubmit: async (e) => {
      e.preventDefault(); err.textContent = '';
      try {
        await api('POST', `/store/orders/${encodeURIComponent(r.order_id)}/receipt`, { tracking: tracking.value.trim() });
        checkout().close(); openOrder(r.order_id);
      } catch (ex) { err.textContent = ex.message; }
    } },
      h('label', { class: 'field' }, 'کد پیگیری بانکی', tracking), err,
      h('div', { class: 'actions' },
        h('button', { class: 'btn primary', type: 'submit' }, 'ثبت و پیگیری سفارش'),
        h('button', { class: 'btn ghost', type: 'button', onclick: () => { checkout().close(); openOrder(r.order_id); } }, 'بعداً ثبت می‌کنم'))));
}

// ---------- order tracking ----------
let pollTimer = null;
const orderDlg = () => $('#orderDlg');

function openOrder(id) {
  if (!orderDlg().open) orderDlg().showModal();
  if (id) loadOrder(id); else askOrderId();
}

function askOrderId() {
  const err = h('p', { class: 'err', role: 'alert' });
  const input = h('input', { required: true, maxlength: 32, dir: 'ltr', autocomplete: 'off', value: lastOrder(), placeholder: 'کد پیگیری سفارش' });
  $('#odBody').replaceChildren(h('form', { onsubmit: (e) => { e.preventDefault(); const v = input.value.trim(); if (v) { rememberOrder(v); loadOrder(v); } } },
    h('h3', { id: 'odTitle' }, 'پیگیری سفارش'),
    h('p', { class: 'muted' }, 'کدی که بعد از ثبت سفارش دریافت کرده‌اید را وارد کنید.'),
    h('label', { class: 'field' }, 'کد پیگیری', input), err,
    h('div', { class: 'actions' }, h('button', { class: 'btn primary', type: 'submit' }, 'نمایش وضعیت'))));
  input.focus();
}

async function loadOrder(id) {
  clearTimeout(pollTimer);
  let o;
  try { o = (await api('GET', `/store/orders/${encodeURIComponent(id)}`)).order; }
  catch (ex) {
    $('#odBody').replaceChildren(h('h3', { id: 'odTitle' }, 'پیگیری سفارش'), h('p', { class: 'err' }, ex.message),
      h('div', { class: 'actions' }, h('button', { class: 'btn ghost', type: 'button', onclick: askOrderId }, 'کد دیگر')));
    return;
  }
  renderOrder(o);
  if (o.status === 'pending' && orderDlg().open) pollTimer = setTimeout(() => loadOrder(id), 8000);
}

function renderOrder(o) {
  const st = {
    pending: o.method === 'zarinpal' ? ['پرداخت هنوز کامل نشده است', ''] : o.receipt_sent ? ['در انتظار تأیید پرداخت', ''] : ['منتظر ثبت کد پیگیری بانکی', ''],
    paid: ['پرداخت تأیید شد', 'ok'], rejected: ['سفارش رد شد', 'bad'], expired: ['مهلت پرداخت تمام شده', 'bad'],
  }[o.status] || [o.status, ''];
  const err = h('p', { class: 'err', role: 'alert' });
  const parts = [
    h('h3', { id: 'odTitle' }, `${o.renewal ? 'تمدید' : 'خرید'} ${o.plan_name}`),
    h('div', { class: 'state ' + st[1] }, h('i'), st[0]),
    h('div', { class: 'pay' },
      h('div', { class: 'kv' }, h('span', {}, 'کد پیگیری'), h('b', {}, o.id), h('button', { type: 'button', class: 'copy', onclick: () => copy(o.id) }, 'کپی')),
      h('div', { class: 'kv' }, h('span', {}, 'مبلغ'), h('b', { class: 'fa' }, money(o.amount)))),
  ];
  if (o.status === 'paid' && o.license_key) {
    parts.push(h('div', { class: 'key' }, h('span', { class: 'muted' }, o.renewal ? 'لایسنس تمدید شد' : 'کد لایسنس شما'),
      h('code', {}, o.license_key),
      h('button', { type: 'button', class: 'btn primary small', onclick: () => copy(o.license_key) }, 'کپی کد'),
      h('p', { class: 'hint' }, o.license_expires_at ? `اعتبار تا ${fmtDay(o.license_expires_at)}` : `${fa(o.duration_days)} روز از اولین فعال‌سازی`)));
    if (store.app && safeLink(store.app.download_url, ['https://']))
      parts.push(h('div', { class: 'actions' }, h('a', { class: 'btn ghost', href: store.app.download_url, rel: 'noopener' }, 'دانلود اپ')));
  } else if (o.status === 'pending' && o.method === 'card' && !o.receipt_sent) {
    const tracking = h('input', { required: true, minlength: 4, maxlength: 40, dir: 'ltr', placeholder: 'کد پیگیری / شماره مرجع تراکنش' });
    parts.push(h('form', { onsubmit: async (e) => {
      e.preventDefault(); err.textContent = '';
      try { await api('POST', `/store/orders/${encodeURIComponent(o.id)}/receipt`, { tracking: tracking.value.trim() }); loadOrder(o.id); }
      catch (ex) { err.textContent = ex.message; }
    } }, h('label', { class: 'field' }, 'کد پیگیری بانکی', tracking), err, h('div', { class: 'actions' }, h('button', { class: 'btn primary', type: 'submit' }, 'ثبت'))));
  } else if (o.status === 'pending') {
    parts.push(h('p', { class: 'hint' }, 'این صفحه خودکار به‌روز می‌شود. بعد از تأیید پرداخت، کد لایسنس همین‌جا نمایش داده می‌شود.'));
  } else if (o.status !== 'paid') {
    parts.push(h('p', { class: 'hint' }, 'اگر مبلغی پرداخت کرده‌اید، با پشتیبانی تماس بگیرید و کد پیگیری را بفرستید.'));
  }
  $('#odBody').replaceChildren(...parts);
}

// ---------- boot ----------
async function init() {
  $('#year').textContent = new Date().toLocaleDateString('fa-IR', { year: 'numeric' });
  $('#modeNew').addEventListener('click', () => setMode(false));
  $('#modeRenew').addEventListener('click', () => { setMode(true); $('#renewKey').focus(); });
  $('#renewKey').addEventListener('input', (e) => { e.target.value = e.target.value.toUpperCase(); });
  $('#trackBtn').addEventListener('click', () => openOrder(''));
  orderDlg().addEventListener('close', () => clearTimeout(pollTimer));

  try {
    const r = await api('GET', '/store/plans');
    store.info = r.store; store.plans = r.plans; store.app = r.app;
  } catch (ex) {
    $('#plansBox').replaceChildren(h('p', { class: 'err' }, ex.message));
    return;
  }
  renderChrome(); renderPlans();
  const wanted = new URLSearchParams(location.search).get('order');
  if (wanted) { rememberOrder(wanted); openOrder(wanted); }
}

init();
