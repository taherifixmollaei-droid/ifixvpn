// IFIXVPN admin panel. No innerHTML with server data anywhere: all text goes through textContent (XSS-safe).
const $ = (s) => document.querySelector(s);
const $$ = (s) => { const el = document.querySelector(s); if (!el) throw new Error("المان پیدا نشد: " + s); return el; };
const TOKEN_KEY = 'ifix_admin_token';
const token = () => sessionStorage.getItem(TOKEN_KEY) || '';

function h(tag, attrs = {}, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (v === true) el.setAttribute(k, '');
    else if (v !== false && v != null) el.setAttribute(k, v);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
}

function toast(msg, isErr = false) {
  const t = $('#toast');
  t.textContent = msg; t.className = 'toast' + (isErr ? ' err' : '');
  clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.add('hidden'), 3500);
}

async function api(method, path, body) {
  const res = await fetch('/admin/api' + path, {
    method,
    headers: { 'content-type': 'application/json', authorization: 'Bearer ' + token() },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401 && path !== '/login') { logout(); throw new Error('نشست منقضی شد'); }
  if (!res.ok) { const e = new Error(data.message || 'خطا (' + res.status + ')'); e.code = data.code; throw e; }
  return data;
}
const act = async (fn, okMsg) => { try { const r = await fn(); if (okMsg) toast(okMsg); return r; } catch (e) { toast(e.message, true); } };

const fmtDate = (s) => (s ? new Date(s).toLocaleString('fa-IR', { dateStyle: 'short', timeStyle: 'short' }) : '—');
const fmtDay = (s) => (s ? new Date(s).toLocaleDateString('fa-IR') : '—');

async function copy(text) {
  try { await navigator.clipboard.writeText(text); toast('کپی شد'); }
  catch { const t = h('textarea'); t.value = text; document.body.append(t); t.select(); document.execCommand('copy'); t.remove(); toast('کپی شد'); }
}

function table(heads, rows) {
  return h('div', { class: 'tablewrap' }, h('table', {},
    h('thead', {}, h('tr', {}, heads.map((x) => h('th', {}, x)))),
    h('tbody', {}, rows)));
}

// ---------- tabs ----------
const TABS = {
  dashboard: ['داشبورد', renderDashboard],
  licenses: ['لایسنس‌ها', renderLicenses],
  orders: ['سفارش‌ها', renderOrders],
  plans: ['پلن‌ها', renderPlans],
  servers: ['کانفیگ‌ها', renderServers],
  subs: ['ساب‌ها', renderSubs],
  versions: ['نسخه‌ها', renderVersions],
  report: ['گزارش فروش', renderReport],
  crashes: ['کرش‌ها', renderCrashes],
  logs: ['لاگ‌ها', renderLogs],
  store: ['فروشگاه', renderStoreSettings],
  account: ['حساب', renderAccount],
};
let current = 'dashboard';

function showTab(name) {
  current = name;
  const nav = $('#tabs'); nav.replaceChildren();
  for (const [k, [label]] of Object.entries(TABS)) nav.append(h('button', { class: k === name ? 'active' : '', onclick: () => showTab(k) }, label));
  const view = $('#view'); view.replaceChildren(h('p', { class: 'muted' }, 'در حال بارگذاری...'));
  TABS[name][1](view).catch((e) => view.replaceChildren(h('p', { class: 'error' }, e.message)));
}

// ---------- dashboard ----------
async function renderDashboard(view) {
  const s = await api('GET', '/stats');
  const card = (label, v) => h('div', { class: 'card stat' }, h('b', {}, v), h('span', { class: 'muted' }, label));
  view.replaceChildren(h('div', { class: 'grid' },
    card('کل لایسنس‌ها', s.licenses), card('لایسنس فعال', s.active_licenses),
    card('دستگاه‌های ثبت‌شده', s.devices), card('فعال در ۲۴ ساعت', s.devices_24h),
    card('کانفیگ فعال', s.servers), card('ساب‌ها', s.subscriptions), card('سفارش در انتظار', s.pending_orders)));
}

// ---------- licenses ----------
async function renderLicenses(view) {
  let q = '';
  const created = h('div');
  const listBox = h('div');

  const form = h('form', { class: 'card', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    const days = f.get('days');
    const r = await act(() => api('POST', '/licenses', {
      label: f.get('label'), max_devices: Number(f.get('devices')) || 1,
      duration_days: days ? Number(days) : null, count: Number(f.get('count')) || 1,
    }), 'لایسنس ساخته شد');
    if (!r) return;
    created.replaceChildren(h('div', { class: 'card' }, h('h2', {}, 'لایسنس‌های جدید'),
      r.licenses.map((l) => h('div', { class: 'toolbar' }, h('code', {}, l.key), h('button', { class: 'small', onclick: () => copy(l.key) }, 'کپی'))),
      h('button', { class: 'small', onclick: () => copy(r.licenses.map((l) => l.key).join('\n')) }, 'کپی همه')));
    load();
  } },
    h('h2', {}, 'ساخت لایسنس'),
    h('div', { class: 'row' },
      h('label', {}, 'عنوان / نام مشتری', h('input', { name: 'label', maxlength: 120 })),
      h('label', {}, 'تعداد دستگاه', h('input', { name: 'devices', type: 'number', min: 1, max: 1000, value: 1 })),
      h('label', {}, 'مدت (روز، خالی = نامحدود)', h('input', { name: 'days', type: 'number', min: 1, placeholder: '30' })),
      h('label', {}, 'تعداد کلید', h('input', { name: 'count', type: 'number', min: 1, max: 200, value: 1 })),
      h('button', { class: 'primary', type: 'submit' }, 'ساخت')));

  const search = h('input', { placeholder: 'جستجو در کلید / عنوان', oninput: (e) => { q = e.target.value; clearTimeout(search.t); search.t = setTimeout(load, 300); } });
  view.replaceChildren(form, created, h('div', { class: 'toolbar' }, search), listBox);

  async function load() {
    const r = await api('GET', '/licenses?limit=200&q=' + encodeURIComponent(q));
    const rows = r.licenses.flatMap((l) => {
      const expired = l.expires_at && new Date(l.expires_at) < new Date();
      const state = l.status === 'revoked' ? h('span', { class: 'pill bad' }, 'غیرفعال')
        : expired ? h('span', { class: 'pill bad' }, 'منقضی')
        : l.first_activated_at ? h('span', { class: 'pill ok' }, 'فعال') : h('span', { class: 'pill warn' }, 'استفاده‌نشده');
      const devRow = h('tr', { class: 'subrow hidden' }, h('td', { colspan: 7 }, 'در حال بارگذاری...'));
      const row = h('tr', {},
        h('td', { class: 'key' }, l.key), h('td', {}, l.label || '—'), h('td', {}, `${l.devices_used} / ${l.max_devices}`),
        h('td', {}, l.expires_at ? fmtDay(l.expires_at) : (l.duration_days ? l.duration_days + ' روز پس از فعال‌سازی' : 'نامحدود')),
        h('td', {}, state), h('td', {}, fmtDate(l.created_at)),
        h('td', {}, h('div', { class: 'actions' },
          h('button', { class: 'small', onclick: () => copy(l.key) }, 'کپی'),
          h('button', { class: 'small', onclick: async () => { devRow.classList.toggle('hidden'); if (!devRow.classList.contains('hidden')) fillDevices(l.id, devRow); } }, 'دستگاه‌ها'),
          h('button', { class: 'small', onclick: () => act(() => api('PATCH', '/licenses/' + l.id, { extend_days: 30 }).then(load), '۳۰ روز تمدید شد') }, '+۳۰ روز'),
          h('button', { class: 'small', onclick: () => act(() => api('PATCH', '/licenses/' + l.id, { max_devices: l.max_devices + 1 }).then(load)) }, '+دستگاه'),
          h('button', { class: 'small', onclick: () => act(() => api('PATCH', '/licenses/' + l.id, { status: l.status === 'active' ? 'revoked' : 'active' }).then(load)) }, l.status === 'active' ? 'غیرفعال' : 'فعال‌سازی'),
          h('button', { class: 'small danger', onclick: () => confirm('این لایسنس و دستگاه‌هایش حذف شود؟') && act(() => api('DELETE', '/licenses/' + l.id).then(load), 'حذف شد') }, 'حذف'))));
      return [row, devRow];
    });
    listBox.replaceChildren(table(['کلید', 'عنوان', 'دستگاه', 'انقضا', 'وضعیت', 'ساخت', ''], rows), h('p', { class: 'muted' }, `${r.total} مورد`));
  }

  async function fillDevices(id, rowEl) {
    const r = await act(() => api('GET', `/licenses/${id}/devices`));
    if (!r) return;
    const td = rowEl.firstChild;
    td.replaceChildren(r.devices.length ? table(['مدل', 'نسخه', 'اولین اتصال', 'آخرین اتصال', 'وضعیت', ''], r.devices.map((d) => h('tr', {},
      h('td', {}, d.device_name || d.device_id.slice(0, 8)), h('td', {}, d.app_version || '—'), h('td', {}, fmtDate(d.first_seen)), h('td', {}, fmtDate(d.last_seen)),
      h('td', {}, d.revoked ? h('span', { class: 'pill bad' }, 'حذف‌شده') : h('span', { class: 'pill ok' }, 'مجاز')),
      h('td', {}, h('div', { class: 'actions' },
        h('button', { class: 'small', onclick: () => act(() => api('PATCH', '/devices/' + d.id, { revoked: !d.revoked }).then(() => fillDevices(id, rowEl).then(load))) }, d.revoked ? 'بازگردانی' : 'حذف دسترسی'),
        h('button', { class: 'small danger', onclick: () => act(() => api('DELETE', '/devices/' + d.id).then(() => fillDevices(id, rowEl).then(load))) }, 'پاک‌کردن')))))) : 'دستگاهی ثبت نشده');
  }
  await load();
}

// ---------- servers ----------
async function renderServers(view) {
  const box = h('div');
  const ta = h('textarea', { placeholder: 'هر خط یک لینک: vless:// vmess:// trojan:// ss://' });
  const nameIn = h('input', { placeholder: 'نام (فقط وقتی یک لینک می‌گذارید)' });
  view.replaceChildren(
    h('div', { class: 'card' }, h('h2', {}, 'افزودن کانفیگ'), ta,
      h('div', { class: 'toolbar' }, nameIn, h('button', { class: 'primary', onclick: async () => {
        const r = await act(() => api('POST', '/servers', { links: ta.value, name: nameIn.value || undefined }));
        if (r) { toast(`${r.added} کانفیگ اضافه شد` + (r.duplicates ? ` (${r.duplicates} تکراری)` : '')); ta.value = ''; nameIn.value = ''; load(); }
      } }, 'افزودن'))),
    box);

  async function load() {
    const r = await api('GET', '/servers');
    box.replaceChildren(table(['نام', 'منبع', 'وضعیت', ''], r.servers.map((s) => h('tr', {},
      h('td', {}, s.name), h('td', {}, s.source_name ? 'ساب: ' + s.source_name : 'دستی'),
      h('td', {}, s.active ? h('span', { class: 'pill ok' }, 'فعال') : h('span', { class: 'pill bad' }, 'خاموش')),
      h('td', {}, h('div', { class: 'actions' },
        h('button', { class: 'small', onclick: () => act(() => api('PATCH', '/servers/' + s.id, { active: !s.active }).then(load)) }, s.active ? 'خاموش' : 'روشن'),
        h('button', { class: 'small', onclick: () => { const n = prompt('نام جدید', s.name); if (n) act(() => api('PATCH', '/servers/' + s.id, { name: n }).then(load)); } }, 'تغییر نام'),
        h('button', { class: 'small danger', onclick: () => confirm('حذف شود؟') && act(() => api('DELETE', '/servers/' + s.id).then(load)) }, 'حذف')))))),
      h('p', { class: 'muted' }, r.servers.length + ' کانفیگ'));
  }
  await load();
}

// ---------- subscriptions ----------
async function renderSubs(view) {
  const box = h('div');
  const name = h('input', { placeholder: 'نام ساب' });
  const url = h('input', { placeholder: 'https://...', class: 'ltr' });
  view.replaceChildren(
    h('div', { class: 'card' }, h('h2', {}, 'افزودن ساب'),
      h('p', { class: 'muted' }, 'کانفیگ‌ها از این لینک خوانده و هر ' + 'چند دقیقه خودکار به‌روز می‌شوند.'),
      h('div', { class: 'row' }, h('label', {}, 'نام', name), h('label', {}, 'آدرس ساب', url),
        h('button', { class: 'primary', onclick: async () => {
          const r = await act(() => api('POST', '/subscriptions', { name: name.value, url: url.value }));
          if (r) { toast(`${r.total} کانفیگ از ساب خوانده شد`); name.value = url.value = ''; load(); }
        } }, 'افزودن'))),
    box);

  async function load() {
    const r = await api('GET', '/subscriptions');
    box.replaceChildren(table(['نام', 'کانفیگ', 'آخرین به‌روزرسانی', 'وضعیت', ''], r.subscriptions.map((s) => h('tr', {},
      h('td', {}, s.name), h('td', {}, s.servers), h('td', {}, fmtDate(s.last_fetched_at)), h('td', { class: 'wrap' }, s.last_status || '—'),
      h('td', {}, h('div', { class: 'actions' },
        h('button', { class: 'small', onclick: () => act(() => api('POST', `/subscriptions/${s.id}/refresh`).then(load), 'به‌روز شد') }, 'به‌روزرسانی'),
        h('button', { class: 'small danger', onclick: () => confirm('ساب و کانفیگ‌هایش حذف شود؟') && act(() => api('DELETE', '/subscriptions/' + s.id).then(load)) }, 'حذف')))))));
  }
  await load();
}

// ---------- versions ----------
async function renderVersions(view) {
  const box = h('div');
  const f = h('form', { class: 'card', onsubmit: async (e) => {
    e.preventDefault(); const d = new FormData(e.target);
    const r = await act(() => api('POST', '/versions', { version: d.get('version'), version_code: Number(d.get('code')), download_url: d.get('url'), notes: d.get('notes'), mandatory: d.get('mandatory') === 'on' }), 'نسخه ثبت شد');
    if (r) { e.target.reset(); load(); }
  } }, h('h2', {}, 'انتشار نسخه جدید اپ'),
    h('div', { class: 'row' },
      h('label', {}, 'نسخه (مثلاً 1.2.0)', h('input', { name: 'version', required: true })),
      h('label', {}, 'version code', h('input', { name: 'code', type: 'number', min: 1, required: true })),
      h('label', {}, 'لینک دانلود APK', h('input', { name: 'url', type: 'url', required: true, class: 'ltr' })),
      h('label', {}, 'توضیحات', h('input', { name: 'notes' })),
      h('label', {}, h('input', { name: 'mandatory', type: 'checkbox', class: 'inline' }), ' اجباری'),
      h('button', { class: 'primary', type: 'submit' }, 'ثبت')));
  view.replaceChildren(f, box);
  async function load() {
    const r = await api('GET', '/versions');
    box.replaceChildren(table(['نسخه', 'code', 'اجباری', 'توضیحات', 'تاریخ', ''], r.versions.map((v) => h('tr', {},
      h('td', {}, v.version), h('td', {}, v.version_code), h('td', {}, v.mandatory ? 'بله' : 'خیر'), h('td', { class: 'wrap' }, v.notes), h('td', {}, fmtDate(v.created_at)),
      h('td', {}, h('button', { class: 'small danger', onclick: () => confirm('حذف شود؟') && act(() => api('DELETE', '/versions/' + v.id).then(load)) }, 'حذف'))))));
  }
  await load();
}

// ---------- orders ----------
const STATUS_FA = { pending: ['در انتظار', 'warn'], paid: ['پرداخت‌شده', 'ok'], rejected: ['رد شده', 'bad'], expired: ['منقضی', 'bad'] };
const fmtMoney = (n) => Number(n).toLocaleString('fa-IR') + ' تومان';

async function renderOrders(view) {
  let status = 'pending';
  const notice = h('div');
  const box = h('div');
  const filter = h('select', { onchange: (e) => { status = e.target.value; load(); } },
    h('option', { value: 'pending' }, 'در انتظار'), h('option', { value: 'paid' }, 'پرداخت‌شده'),
    h('option', { value: 'rejected' }, 'رد شده'), h('option', { value: 'expired' }, 'منقضی'), h('option', { value: '' }, 'همه'));
  view.replaceChildren(h('div', { class: 'toolbar' }, filter, h('button', { class: 'small', onclick: () => load() }, 'تازه‌سازی')), notice, box);

  async function approve(o) {
    if (!confirm(`پرداخت سفارش #${o.id} (${fmtMoney(o.amount)}) را تأیید می‌کنید؟`)) return;
    const r = await act(() => api('POST', `/orders/${o.id}/approve`));
    if (!r) return;
    notice.replaceChildren(h('div', { class: 'card' }, h('h2', {}, `سفارش #${o.id} تأیید شد`),
      h('p', { class: 'muted' }, 'مشتری همین کلید را در صفحه پیگیری سفارش هم می‌بیند.'),
      h('div', { class: 'toolbar' }, h('code', {}, r.license_key), h('button', { class: 'small', onclick: () => copy(r.license_key) }, 'کپی'))));
    load();
  }

  async function load() {
    const r = await api('GET', '/orders?limit=200' + (status ? '&status=' + status : ''));
    box.replaceChildren(table(['#', 'پلن', 'مبلغ', 'روش', 'تماس مشتری', 'کد پیگیری', 'نوع', 'وضعیت', 'زمان', ''], r.orders.map((o) => {
      const [label, cls] = STATUS_FA[o.status] || [o.status, ''];
      const open = o.status === 'pending' || o.status === 'expired';
      return h('tr', {},
        h('td', {}, o.id), h('td', {}, o.plan_name), h('td', {}, fmtMoney(o.amount)),
        h('td', {}, o.method === 'card' ? 'کارت‌به‌کارت' : 'درگاه'),
        h('td', { class: 'wrap' }, o.contact), h('td', { class: 'key' }, o.tracking || o.ref_id || '—'),
        h('td', {}, o.renewal ? 'تمدید' : 'جدید'),
        h('td', {}, h('span', { class: 'pill ' + cls }, label)), h('td', {}, fmtDate(o.created_at)),
        h('td', {}, open ? h('div', { class: 'actions' },
          h('button', { class: 'small', onclick: () => approve(o) }, 'تأیید پرداخت'),
          h('button', { class: 'small danger', onclick: () => confirm('رد شود؟') && act(() => api('POST', `/orders/${o.id}/reject`).then(load), 'رد شد') }, 'رد')) : (o.license_key ? h('code', {}, o.license_key) : '')));
    })), h('p', { class: 'muted' }, r.orders.length + ' سفارش'));
  }
  await load();
}

// ---------- plans ----------
async function renderPlans(view) {
  const box = h('div');
  const f = h('form', { class: 'card', onsubmit: async (e) => {
    e.preventDefault(); const d = new FormData(e.target);
    const r = await act(() => api('POST', '/plans', {
      name: d.get('name'), price: Number(d.get('price')), duration_days: Number(d.get('days')), max_devices: Number(d.get('devices')) || 1,
      badge: d.get('badge') || '', description: d.get('description') || '', sort: Number(d.get('sort')) || 0,
    }), 'پلن ساخته شد');
    if (r) { e.target.reset(); load(); }
  } }, h('h2', {}, 'پلن جدید'),
    h('p', { class: 'muted' }, 'فقط پلن‌های فعال با قیمت بیشتر از صفر در سایت نمایش داده می‌شوند. قیمت به تومان است.'),
    h('div', { class: 'row' },
      h('label', {}, 'نام پلن', h('input', { name: 'name', required: true, maxlength: 80 })),
      h('label', {}, 'قیمت (تومان)', h('input', { name: 'price', type: 'number', min: 1, required: true })),
      h('label', {}, 'مدت (روز)', h('input', { name: 'days', type: 'number', min: 1, max: 3650, required: true })),
      h('label', {}, 'تعداد دستگاه', h('input', { name: 'devices', type: 'number', min: 1, max: 1000, value: 1 })),
      h('label', {}, 'برچسب (مثلاً پرفروش)', h('input', { name: 'badge', maxlength: 30 })),
      h('label', {}, 'ترتیب نمایش', h('input', { name: 'sort', type: 'number', value: 0 })),
      h('label', {}, 'توضیح کوتاه', h('input', { name: 'description', maxlength: 300 })),
      h('button', { class: 'primary', type: 'submit' }, 'ساخت')));
  view.replaceChildren(f, box);

  async function load() {
    const r = await api('GET', '/plans');
    box.replaceChildren(table(['نام', 'قیمت', 'مدت', 'دستگاه', 'برچسب', 'وضعیت', ''], r.plans.map((p) => h('tr', {},
      h('td', {}, p.name), h('td', {}, fmtMoney(p.price)), h('td', {}, p.duration_days + ' روز'), h('td', {}, p.max_devices), h('td', {}, p.badge || '—'),
      h('td', {}, p.active ? h('span', { class: 'pill ok' }, 'فعال') : h('span', { class: 'pill bad' }, 'مخفی')),
      h('td', {}, h('div', { class: 'actions' },
        h('button', { class: 'small', onclick: () => act(() => api('PATCH', '/plans/' + p.id, { active: !p.active }).then(load)) }, p.active ? 'مخفی' : 'نمایش'),
        h('button', { class: 'small', onclick: () => { const v = prompt('قیمت جدید (تومان)', p.price); if (v && Number(v) > 0) act(() => api('PATCH', '/plans/' + p.id, { price: Number(v) }).then(load)); } }, 'تغییر قیمت'),
        h('button', { class: 'small danger', onclick: () => confirm('پلن حذف شود؟ سفارش‌های قبلی حفظ می‌شوند.') && act(() => api('DELETE', '/plans/' + p.id).then(load)) }, 'حذف')))))),
      h('p', { class: 'muted' }, r.plans.length + ' پلن'));
  }
  await load();
}

// ---------- store settings ----------
async function renderStoreSettings(view) {
  const r = await api('GET', '/settings');
  const s = r.settings;
  const field = (name, label, hint, ltr) => h('label', {}, label, h('input', { name, value: s[name] || '', class: ltr ? 'ltr' : '' }), hint ? h('span', { class: 'muted' }, hint) : null);
  view.replaceChildren(h('form', { class: 'card', onsubmit: async (e) => {
    e.preventDefault(); const d = new FormData(e.target);
    const body = {}; for (const k of Object.keys(s)) body[k] = String(d.get(k) || '');
    await act(() => api('PUT', '/settings', body), 'ذخیره شد');
  } }, h('h2', {}, 'تنظیمات فروشگاه'),
    h('p', { class: 'muted' }, 'کارت‌به‌کارت وقتی فعال می‌شود که شماره کارت را وارد کنید. پرداخت آنلاین (زرین‌پال) با متغیر ZARINPAL_MERCHANT_ID در فایل .env سرور فعال می‌شود.'),
    h('div', { class: 'row' },
      field('store_name', 'نام فروشگاه'),
      field('support_url', 'لینک پشتیبانی (https:// یا tg://)', 'در اپ و سایت نمایش داده می‌شود', true),
      field('card_number', 'شماره کارت', '', true), field('card_owner', 'نام صاحب کارت'), field('card_bank', 'بانک'),
      field('payment_note', 'توضیح پرداخت (اختیاری)'),
      h('button', { class: 'primary', type: 'submit' }, 'ذخیره'))));
}

// ---------- sales report ----------
const toman = (n) => new Intl.NumberFormat('fa-IR').format(Math.round(n || 0));
const SVGNS = 'http://www.w3.org/2000/svg';
const svg = (tag, attrs = {}) => { const e = document.createElementNS(SVGNS, tag); for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v); return e; };

function barChart(daily) {
  const W = 720, H = 180, pad = 4, max = Math.max(1, ...daily.map((d) => d.revenue));
  const bw = (W - pad * 2) / daily.length;
  const root = svg('svg', { viewBox: `0 0 ${W} ${H}`, class: 'chart', role: 'img', 'aria-label': 'درآمد روزانه' });
  daily.forEach((d, i) => {
    const bh = Math.max(d.revenue > 0 ? 2 : 0, (d.revenue / max) * (H - 24));
    const r = svg('rect', { x: pad + i * bw + 1, y: H - 16 - bh, width: Math.max(1, bw - 2), height: bh, rx: 2, class: 'bar' });
    const t = svg('title'); t.textContent = `${d.day}: ${toman(d.revenue)} تومان، ${d.orders} سفارش`; r.append(t);
    root.append(r);
  });
  return root;
}

async function downloadCsv() {
  const res = await fetch('/admin/api/reports/orders.csv', { headers: { authorization: 'Bearer ' + token() } });
  if (!res.ok) throw new Error('دریافت فایل ناموفق بود');
  const url = URL.createObjectURL(await res.blob());
  const a = h('a', { href: url, download: 'orders.csv' }); document.body.append(a); a.click(); a.remove(); URL.revokeObjectURL(url);
}

async function renderReport(view) {
  const days = Number(view.dataset.days || 30);
  const r = await api('GET', '/reports/sales?days=' + days);
  const t = r.totals, card = (label, v) => h('div', { class: 'card stat' }, h('b', {}, v), h('span', { class: 'muted' }, label));
  const sel = h('select', { onchange: (e) => { view.dataset.days = e.target.value; renderReport(view).catch((x) => toast(x.message, true)); } },
    [7, 30, 90, 365].map((n) => h('option', { value: n, selected: n === days }, n + ' روز اخیر')));
  view.replaceChildren(
    h('div', { class: 'toolbar' }, sel, h('button', { onclick: () => act(downloadCsv) }, 'خروجی CSV سفارش‌ها')),
    h('div', { class: 'grid' },
      card('درآمد (تومان)', toman(t.revenue)), card('سفارش پرداخت‌شده', t.paid_orders), card('تمدید', t.renewals),
      card('در انتظار تأیید', t.pending_orders), card('مبلغ در انتظار', toman(t.pending_amount))),
    h('div', { class: 'card' }, h('h2', {}, 'درآمد روزانه'), barChart(r.daily), h('p', { class: 'muted' }, 'روزها به وقت تهران حساب می‌شوند.')),
    h('div', { class: 'grid2' },
      h('div', { class: 'card' }, h('h2', {}, 'به تفکیک پلن'), table(['پلن', 'تعداد', 'درآمد'], r.by_plan.map((p) => h('tr', {}, h('td', {}, p.plan_name), h('td', {}, p.orders), h('td', {}, toman(p.revenue)))))),
      h('div', { class: 'card' }, h('h2', {}, 'به تفکیک روش'), table(['روش', 'تعداد', 'درآمد'], r.by_method.map((p) => h('tr', {}, h('td', {}, p.method === 'card' ? 'کارت‌به‌کارت' : 'درگاه'), h('td', {}, p.orders), h('td', {}, toman(p.revenue))))))));
}

// ---------- crashes ----------
async function renderCrashes(view) {
  const r = await api('GET', '/crashes');
  const clear = h('button', { class: 'danger', onclick: () => confirm('همه گزارش‌ها پاک شود؟') && act(async () => { await api('DELETE', '/crashes'); renderCrashes(view); }, 'پاک شد') }, 'پاک کردن همه');
  view.replaceChildren(h('div', { class: 'toolbar' }, h('span', { class: 'muted' }, r.crashes.length + ' گزارش (آخرین ۱۰۰ مورد)'), clear),
    ...(r.crashes.length ? r.crashes.map((c) => h('details', { class: 'card crash' },
      h('summary', {}, fmtDate(c.at) + ' · نسخه ' + c.app_version + ' · ' + c.device + ' · Android ' + c.android),
      h('pre', { class: 'trace' }, c.trace))) : [h('p', { class: 'muted' }, 'گزارشی نیست.')]));
}

// ---------- logs ----------
async function renderLogs(view) {
  const r = await api('GET', '/logs?limit=200');
  view.replaceChildren(table(['زمان', 'عامل', 'رویداد', 'جزئیات'], r.logs.map((l) => h('tr', {},
    h('td', {}, fmtDate(l.at)), h('td', {}, l.actor), h('td', {}, l.action), h('td', { class: 'wrap key' }, JSON.stringify(l.detail))))));
}

// ---------- account ----------
async function renderAccount(view) {
  const pw = h('form', { class: 'card narrow', onsubmit: async (e) => {
    e.preventDefault(); const d = new FormData(e.target);
    const r = await act(() => api('POST', '/password', { current: d.get('current'), next: d.get('next') }), 'رمز تغییر کرد');
    if (r) e.target.reset();
  } }, h('h2', {}, 'تغییر رمز عبور'),
    h('label', {}, 'رمز فعلی', h('input', { name: 'current', type: 'password', required: true, autocomplete: 'current-password' })),
    h('label', {}, 'رمز جدید (حداقل ۱۰ کاراکتر)', h('input', { name: 'next', type: 'password', minlength: 10, required: true, autocomplete: 'new-password' })),
    h('button', { class: 'primary', type: 'submit' }, 'ذخیره'));
  const box = h('div', { class: 'card narrow' });
  view.replaceChildren(pw, box);
  await render2fa(box);
}

async function render2fa(box) {
  const st = await api('GET', '/2fa');
  const again = () => render2fa(box).catch((e) => toast(e.message, true));
  if (!st.enabled) {
    box.replaceChildren(h('h2', {}, 'ورود دومرحله‌ای (2FA)'),
      h('p', { class: 'muted' }, 'غیرفعال است. با یک اپ Authenticator (مثل Google Authenticator، Aegis یا 2FAS) فعالش کنید.'),
      h('button', { class: 'primary', onclick: async () => {
        const s = await act(() => api('POST', '/2fa/setup'));
        if (!s) return;
        box.replaceChildren(h('h2', {}, 'فعال‌سازی 2FA'),
          h('p', {}, 'در اپ Authenticator گزینه‌ی «وارد کردن کلید» را بزنید و این کلید را وارد کنید (نوع: بر اساس زمان):'),
          h('p', { class: 'key wrap', dir: 'ltr' }, s.secret),
          h('button', { onclick: () => copy(s.secret) }, 'کپی کلید'),
          h('p', { class: 'muted' }, 'اگر اپ شما لینک otpauth می‌پذیرد: ', h('span', { class: 'key wrap', dir: 'ltr' }, s.uri)),
          h('form', { onsubmit: async (e) => { e.preventDefault(); const ok = await act(() => api('POST', '/2fa/enable', { otp: new FormData(e.target).get('otp') }), 'ورود دومرحله‌ای فعال شد'); if (ok) again(); } },
            h('label', {}, 'کد ۶ رقمی نمایش‌داده‌شده در اپ', h('input', { name: 'otp', inputmode: 'numeric', maxlength: 6, pattern: '[0-9]{6}', required: true, autocomplete: 'one-time-code' })),
            h('button', { class: 'primary', type: 'submit' }, 'تأیید و فعال‌سازی')));
      } }, 'فعال‌سازی'));
  } else {
    box.replaceChildren(h('h2', {}, 'ورود دومرحله‌ای (2FA)'), h('p', {}, 'فعال است ✓'),
      h('form', { onsubmit: async (e) => { e.preventDefault(); const d = new FormData(e.target); const ok = await act(() => api('POST', '/2fa/disable', { password: d.get('password'), otp: d.get('otp') }), 'غیرفعال شد'); if (ok) again(); } },
        h('label', {}, 'رمز عبور', h('input', { name: 'password', type: 'password', required: true, autocomplete: 'current-password' })),
        h('label', {}, 'کد ۶ رقمی', h('input', { name: 'otp', inputmode: 'numeric', maxlength: 6, pattern: '[0-9]{6}', required: true, autocomplete: 'one-time-code' })),
        h('button', { class: 'danger', type: 'submit' }, 'غیرفعال کردن')));
  }
}

// ---------- session ----------
function logout() { sessionStorage.removeItem(TOKEN_KEY); start(); }
function start() {
  const authed = !!token();
  $('#login').classList.toggle('hidden', authed);
  $('#app').classList.toggle('hidden', !authed);
  if (authed) showTab(current);
}

$('#loginForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  const d = new FormData(e.target); $('#loginError').textContent = '';
  try {
    const r = await api('POST', '/login', { username: d.get('username'), password: d.get('password'), otp: d.get('otp') || undefined });
    sessionStorage.setItem(TOKEN_KEY, r.token); e.target.reset(); $('#otpRow').classList.add('hidden'); start();
  } catch (err) {
    if (err.code === 'otp_required') { $('#otpRow').classList.remove('hidden'); $('#otpRow input').focus(); }
    $('#loginError').textContent = err.message;
  }
});
$('#logout').addEventListener('click', logout);
start();
