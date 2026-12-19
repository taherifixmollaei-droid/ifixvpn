const $ = (s, r = document) => r.querySelector(s);
const h = (tag, attrs = {}, ...kids) => {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') el.className = v;
    else if (k === 'html') el.innerHTML = v;
    else if (k.startsWith('on') && typeof v === 'function') el[k] = v;
    else if (v !== false && v != null) el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat()) if (c != null && c !== false) el.append(c.nodeType ? c : document.createTextNode(String(c)));
  return el;
};
const toman = (n) => Number(n || 0).toLocaleString('fa-IR') + ' تومان';
const fmt = (d) => d ? new Date(d).toLocaleString('fa-IR') : '—';
const toast = (msg) => { const t = $('#toast'); t.textContent = msg; t.classList.remove('hidden'); setTimeout(() => t.classList.add('hidden'), 2800); };
const tokenKey = 'ifix_admin_token';
let token = localStorage.getItem(tokenKey) || '';
let current = 'dashboard';

async function api(method, path, body, raw = false) {
  const opt = { method, headers: {} };
  if (token) opt.headers.Authorization = 'Bearer ' + token;
  if (body !== undefined) { opt.headers['Content-Type'] = 'application/json'; opt.body = JSON.stringify(body); }
  const res = await fetch('/admin/api' + path, opt);
  if (res.status === 401) { logout(false); throw new Error('نشست منقضی شد؛ دوباره وارد شوید'); }
  if (raw) return res;
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.message || data.error || ('خطا ' + res.status));
  return data;
}

function table(heads, rows) {
  return h('div', { class: 'tablewrap' }, h('table', {},
    h('thead', {}, h('tr', {}, ...heads.map((x) => h('th', {}, x)))),
    h('tbody', {}, ...rows)));
}

const TABS = {
  dashboard: ['داشبورد', renderDashboard],
  licenses: ['لایسنس‌ها', renderLicenses],
  orders: ['سفارش‌ها', renderOrders],
  plans: ['پلن‌ها', renderPlans],
  servers: ['سرورها', renderServers],
  subscriptions: ['ساب‌ها', renderSubs],
  versions: ['نسخه اپ', renderVersions],
  crashes: ['کرش‌ها', renderCrashes],
  analytics: ['گزارش فروش', renderAnalytics],
  logs: ['لاگ‌ها', renderLogs],
  settings: ['تنظیمات', renderSettings],
  account: ['حساب', renderAccount],
};

function showTab(name) {
  current = name;
  const nav = $('#tabs'); nav.replaceChildren();
  for (const [k, [label]] of Object.entries(TABS)) {
    nav.append(h('button', { class: k === name ? 'active' : '', onclick: () => showTab(k) }, label));
  }
  $('#pageTitle').textContent = TABS[name][0];
  const view = $('#view');
  view.replaceChildren(h('p', { class: 'muted' }, 'در حال بارگذاری…'));
  TABS[name][1](view).catch((e) => view.replaceChildren(h('p', { class: 'error' }, e.message)));
}

function card(label, v, cls = '') {
  return h('div', { class: 'card stat ' + cls }, h('b', {}, v), h('span', { class: 'muted' }, label));
}

async function renderDashboard(view) {
  const s = await api('GET', '/stats');
  let health = null;
  try { health = await api('GET', '/ops/health'); } catch (_) {}

  const pendingRows = (s.pending_list || []).map((o) => h('tr', {},
    h('td', {}, o.plan_name),
    h('td', {}, toman(o.amount)),
    h('td', {}, o.method === 'card' ? 'کارت' : 'زرین‌پال'),
    h('td', {}, o.contact || '—'),
    h('td', {}, o.tracking || '—'),
    h('td', {}, fmt(o.created_at)),
    h('td', {}, h('button', { class: 'ok', onclick: async () => { await api('POST', `/orders/${o.id}/approve`); toast('تأیید شد'); showTab('dashboard'); } }, 'تأیید'),
      ' ',
      h('button', { class: 'danger', onclick: async () => {
        const reason = prompt('دلیل رد (اختیاری):') || '';
        await api('POST', `/orders/${o.id}/reject`, { reason });
        toast('رد شد'); showTab('dashboard');
      } }, 'رد'))));

  view.replaceChildren(
    h('div', { class: 'grid' },
      card('لایسنس فعال', s.active_licenses, 'ok'),
      card('منقضی‌شده', s.expired_licenses, 'warn'),
      card('۷ روز تا انقضا', s.expiring_7d, 'warn'),
      card('در انتظار پرداخت', s.pending_orders, s.pending_orders ? 'err' : ''),
      card('درآمد امروز', toman(s.revenue_today), 'primary'),
      card('درآمد ۷ روز', toman(s.revenue_7d)),
      card('درآمد ۳۰ روز', toman(s.revenue_30d)),
      card('سفارش امروز', s.orders_today),
      card('دستگاه ۲۴س', s.devices_24h),
      card('تست رایگان ۳۰ر', s.trials_30d),
      card('تبدیل تست→خرید', (s.trial_conversion_pct || 0) + '%', 'ok'),
      card('کرش ۷ روز', s.crashes_7d, s.crashes_7d ? 'err' : ''),
      card('نسخه اپ', s.app_version || '—'),
    ),
    h('div', { class: 'panel', style: 'margin-top:16px' },
      h('h2', {}, 'وضعیت سیستم'),
      health ? h('div', { class: 'grid' },
        card('دیتابیس', health.db_ok ? 'OK' : 'DOWN', health.db_ok ? 'ok' : 'err'),
        card('سرور active', health.servers_active, health.warn_no_servers ? 'err' : 'ok'),
        card('سرور healthy', health.servers_healthy, 'ok'),
        card('activate OK', health.activate_ok),
        card('activate fail', health.activate_fail, health.activate_fail ? 'warn' : ''),
        card('uptime (ثانیه)', health.uptime_sec),
      ) : h('p', { class: 'muted' }, 'وضعیت سیستم در دسترس نیست'),
    ),
    h('div', { class: 'panel', style: 'margin-top:16px' },
      h('h2', {}, 'صف سفارش‌های در انتظار'),
      (s.pending_list || []).length
        ? table(['پلن', 'مبلغ', 'روش', 'تماس', 'پیگیری', 'زمان', ''], pendingRows)
        : h('p', { class: 'muted' }, 'سفارش معلقی نیست.')),
  );
}


function expiryBar(expiresAt, durationDays, createdAt, firstActivatedAt) {
  if (!expiresAt) {
    return h('div', { class: 'exp-cell' },
      h('span', { class: 'muted' }, 'بدون انقضا'),
      h('div', { class: 'exp-track' }, h('div', { class: 'exp-fill ok', style: 'width:100%' })),
    );
  }
  const end = new Date(expiresAt).getTime();
  const now = Date.now();
  const daysLeft = Math.ceil((end - now) / 86400000);
  let total = Number(durationDays) || 0;
  if (!total || total < 1) {
    const startSrc = firstActivatedAt || createdAt;
    if (startSrc) {
      total = Math.max(1, Math.round((end - new Date(startSrc).getTime()) / 86400000));
    } else {
      total = Math.max(1, daysLeft > 0 ? daysLeft : 1);
    }
  }
  const remaining = Math.max(0, daysLeft);
  const pct = Math.max(0, Math.min(100, Math.round((remaining / total) * 100)));
  let tone = 'ok';
  if (daysLeft <= 0) tone = 'err';
  else if (daysLeft <= 7) tone = 'warn';
  const label = daysLeft <= 0
    ? ('منقضی' + (daysLeft < 0 ? (' · ' + Math.abs(daysLeft) + 'روز پیش') : ''))
    : (remaining + ' روز مانده');
  return h('div', { class: 'exp-cell' },
    h('div', { class: 'exp-meta' },
      h('span', {}, label),
      h('span', { class: 'muted' }, fmt(expiresAt)),
    ),
    h('div', { class: 'exp-track' },
      h('div', { class: 'exp-fill ' + tone, style: 'width:' + pct + '%' }),
    ),
  );
}


async function showLicenseDetail(id) {
  const r = await api('GET', '/licenses/' + id);
  const l = r.license;
  const devRows = (r.devices || []).map((d) => h('tr', {},
    h('td', { class: 'mono' }, (d.device_id || '').slice(0, 12)),
    h('td', {}, d.device_name || '—'),
    h('td', {}, d.app_version || '—'),
    h('td', {}, fmt(d.last_seen)),
    h('td', {}, d.revoked ? 'حذف‌شده' : 'فعال'),
  ));
  const logRows = (r.audit || []).map((x) => h('tr', {},
    h('td', {}, x.actor || '—'),
    h('td', {}, x.action || '—'),
    h('td', { class: 'mono' }, JSON.stringify(x.detail || {})),
    h('td', {}, fmt(x.at)),
  ));
  const overlay = h('div', { class: 'panel', style: 'margin-top:12px' },
    h('h2', {}, 'جزئیات لایسنس'),
    h('p', { class: 'mono' }, l.key),
    h('p', {}, (l.label || '—') + ' · ' + (l.status || '') + ' · دستگاه ' + (l.devices_used || 0) + '/' + l.max_devices),
    expiryBar(l.expires_at, l.duration_days, l.created_at, l.first_activated_at),
    h('h3', {}, 'دستگاه‌ها'),
    table(['شناسه', 'نام', 'نسخه', 'آخرین بازدید', 'وضعیت'], devRows),
    h('h3', {}, 'Audit'),
    table(['actor', 'action', 'detail', 'زمان'], logRows),
    h('button', { onclick: () => overlay.remove() }, 'بستن'),
  );
  document.getElementById('view').appendChild(overlay);
  overlay.scrollIntoView({ behavior: 'smooth' });
}

async function renderLicenses(view) {
  let q = '';
  let statusFilter = 'all';
  const box = h('div');
  const created = h('div');
  const selected = new Set();

  const load = async () => {
    const r = await api('GET', `/licenses?q=${encodeURIComponent(q)}&status=${encodeURIComponent(statusFilter)}&limit=100`);
    selected.clear();
    const rows = r.licenses.map((l) => {
      const exp = l.expires_at ? new Date(l.expires_at) : null;
      const expired = exp && exp < new Date();
      return h('tr', {},
        h('td', {}, h('input', { type: 'checkbox', onclick: (e) => { if (e.target.checked) selected.add(l.id); else selected.delete(l.id); } })),
        h('td', { class: 'mono' }, l.key),
        h('td', {}, l.label || '—'),
        h('td', {}, l.tags || '—'),
        h('td', {}, `${l.devices_used}/${l.max_devices}`),
        h('td', {}, expiryBar(l.expires_at, l.duration_days, l.created_at, l.first_activated_at)),
        h('td', {}, h('span', { class: 'badge ' + (l.status === 'revoked' ? 'err' : expired ? 'warn' : 'ok') }, l.status === 'revoked' ? 'باطل' : expired ? 'منقضی' : 'فعال')),
        h('td', {},
          h('button', { onclick: async () => {
            await api('PATCH', `/licenses/${l.id}`, { extend_days: 30 });
            toast('+۳۰ روز'); load();
          } }, '+۳۰روز'),
          ' ',
          h('button', { onclick: async () => {
            await api('PATCH', `/licenses/${l.id}`, { status: l.status === 'revoked' ? 'active' : 'revoked' });
            load();
          } }, l.status === 'revoked' ? 'فعال‌سازی' : 'باطل'),
          ' ',
          h('button', { class: 'ghost', onclick: () => { navigator.clipboard.writeText(l.key); toast('کپی شد'); } }, 'کپی'),
          ' ',
          h('button', { class: 'ghost', onclick: () => showLicenseDetail(l.id) }, 'جزئیات'),
        ),
      );
    });
    box.replaceChildren(
      h('div', { class: 'row' },
        ...[['all','همه'],['active','فعال'],['expiring_7d','۷روز'],['expired','منقضی'],['revoked','باطل']].map(([v,lab]) =>
          h('button', { class: statusFilter === v ? '' : 'ghost', onclick: () => { statusFilter = v; load(); } }, lab)
        ),
      ),
      h('p', { class: 'muted' }, `${r.total} مورد`),
      table(['', 'کلید', 'عنوان', 'تگ', 'دستگاه', 'انقضا', 'وضعیت', ''], rows),
    );
  };

  const form = h('form', { class: 'panel', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    const body = {
      label: f.get('label'), note: f.get('note'), max_devices: Number(f.get('devices')) || 1,
      duration_days: Number(f.get('days')) || null, count: Number(f.get('count')) || 1,
    };
    if (!body.duration_days) body.duration_days = null;
    const r = await api('POST', '/licenses', body);
    created.replaceChildren(h('p', {}, 'ساخته شد:'), ...r.licenses.map((l) => h('div', { class: 'mono' }, l.key)));
    toast(`${r.licenses.length} لایسنس`); e.target.reset(); load();
  } },
    h('h2', {}, 'ساخت لایسنس'),
    h('div', { class: 'row' },
      h('label', {}, 'عنوان', h('input', { name: 'label' })),
      h('label', {}, 'یادداشت', h('input', { name: 'note' })),
      h('label', {}, 'دستگاه', h('input', { name: 'devices', type: 'number', value: '1', min: '1' })),
      h('label', {}, 'روز', h('input', { name: 'days', type: 'number', placeholder: 'خالی=بی‌نهایت' })),
      h('label', {}, 'تعداد', h('input', { name: 'count', type: 'number', value: '1', min: '1', max: '200' })),
    ),
    h('button', { class: 'primary', type: 'submit' }, 'ساخت'),
  );

  view.replaceChildren(
    form, created,
    h('div', { class: 'row' },
      h('input', { placeholder: 'جستجو کلید / عنوان / یادداشت…', style: 'max-width:280px', onkeydown: (e) => { if (e.key === 'Enter') { q = e.target.value.trim(); load(); } } }),
      h('button', { onclick: (e) => { const inp = e.target.parentElement.querySelector('input'); q = inp.value.trim(); load(); } }, 'جستجو'),
      h('button', { onclick: async () => { if (!selected.size) return toast('ردیفی انتخاب نشده'); await api('POST', '/licenses/bulk', { ids: [...selected], action: 'extend', days: 30 }); toast('تمدید گروهی'); load(); } }, 'تمدید ۳۰روز انتخاب‌ها'),
      h('button', { class: 'danger', onclick: async () => { if (!selected.size) return toast('ردیفی انتخاب نشده'); if (!confirm('باطل شوند؟')) return; await api('POST', '/licenses/bulk', { ids: [...selected], action: 'revoke' }); load(); } }, 'باطل گروهی'),
      h('button', { class: 'ghost', onclick: async () => {
        const res = await api('GET', '/licenses/export', undefined, true);
        const blob = await res.blob();
        const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = 'licenses.csv'; a.click();
      } }, 'خروجی CSV'),
    ),
    box,
  );
  await load();
}

async function renderOrders(view) {
  let status = 'pending';
  const box = h('div');
  const load = async () => {
    const r = await api('GET', `/orders?status=${status}&limit=100`);
    const rows = r.orders.map((o) => h('tr', {},
      h('td', {}, o.id),
      h('td', {}, o.plan_name),
      h('td', {}, toman(o.amount)),
      h('td', {}, o.method === 'card' ? 'کارت' : 'درگاه'),
      h('td', {}, o.contact || '—'),
      h('td', {}, o.tracking || '—'),
      h('td', {}, o.license_key || '—'),
      h('td', {}, h('span', { class: 'badge ' + (o.status === 'paid' ? 'ok' : o.status === 'pending' ? 'warn' : 'err') }, o.status)),
      h('td', {}, fmt(o.created_at)),
      h('td', {}, o.status === 'pending' || o.status === 'expired' ? h('span', {},
        h('button', { class: 'ok', onclick: async () => { await api('POST', `/orders/${o.id}/approve`); toast('تأیید'); load(); } }, 'تأیید'),
        ' ',
        h('button', { class: 'danger', onclick: async () => { const reason = prompt('دلیل رد:') || ''; await api('POST', `/orders/${o.id}/reject`, { reason }); load(); } }, 'رد'),
      ) : h('button', { class: 'ghost', onclick: async () => { const note = prompt('یادداشت ادمین:', o.admin_note || '') || ''; await api('PATCH', `/orders/${o.id}/note`, { note }); toast('ذخیره'); } }, 'یادداشت')),
    ));
    box.replaceChildren(table(['#', 'پلن', 'مبلغ', 'روش', 'تماس', 'پیگیری', 'لایسنس', 'وضعیت', 'زمان', ''], rows));
  };
  view.replaceChildren(
    h('div', { class: 'row' },
      ...['pending', 'paid', 'rejected', 'expired'].map((s) => h('button', { class: status === s ? 'primary' : '', onclick: () => { status = s; load(); } }, s)),
      h('button', { class: 'ghost', onclick: async () => {
        const res = await api('GET', '/orders/export', undefined, true).catch(() => null);
        if (!res) { toast('خروجی سفارش در API'); return; }
        const blob = await res.blob();
        const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = 'orders.csv'; a.click();
      } }, 'CSV'),
    ),
    box,
  );
  await load();
}

async function renderPlans(view) {
  const box = h('div');
  const load = async () => {
    const r = await api('GET', '/plans');
    box.replaceChildren(table(['نام', 'قیمت', 'مدت', 'دستگاه', 'برچسب', 'وضعیت', ''],
      r.plans.map((p) => h('tr', {},
        h('td', {}, p.name), h('td', {}, toman(p.price)), h('td', {}, p.duration_days + ' روز'),
        h('td', {}, p.max_devices), h('td', {}, p.badge || '—'),
        h('td', {}, h('span', { class: 'badge ' + (p.active ? 'ok' : 'err') }, p.active ? 'فعال' : 'خاموش')),
      ))));
  };
  const form = h('form', { class: 'panel', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    await api('POST', '/plans', {
      name: f.get('name'), price: Number(f.get('price')), duration_days: Number(f.get('days')),
      max_devices: Number(f.get('devices')) || 1, badge: f.get('badge') || '', description: f.get('desc') || '',
    });
    toast('پلن اضافه شد'); e.target.reset(); load();
  } },
    h('h2', {}, 'پلن جدید'),
    h('div', { class: 'row' },
      h('label', {}, 'نام', h('input', { name: 'name', required: true })),
      h('label', {}, 'قیمت (تومان)', h('input', { name: 'price', type: 'number', required: true })),
      h('label', {}, 'روز', h('input', { name: 'days', type: 'number', value: '30' })),
      h('label', {}, 'دستگاه', h('input', { name: 'devices', type: 'number', value: '1' })),
      h('label', {}, 'برچسب', h('input', { name: 'badge' })),
    ),
    h('button', { class: 'primary', type: 'submit' }, 'ذخیره'),
  );
  view.replaceChildren(form, box);
  await load();
}

async function renderServers(view) {
  const box = h('div');
  const load = async () => {
    const r = await api('GET', '/servers');
    const rows = (r.servers || []).map((s) => h('tr', {},
      h('td', {}, s.name),
      h('td', { class: 'mono', title: s.link }, String(s.link || '').slice(0, 48) + (String(s.link || '').length > 48 ? '…' : '')),
      h('td', {}, s.source_name || (s.source_id ? '#' + s.source_id : 'دستی')),
      h('td', {}, h('span', { class: 'badge ' + (s.active ? 'ok' : 'err') }, s.active ? 'فعال' : 'خاموش')),
      h('td', {}, String(s.sort ?? 0)),
      h('td', {},
        h('button', { onclick: async () => {
          await api('PATCH', `/servers/${s.id}`, { active: !s.active });
          toast(s.active ? 'غیرفعال شد' : 'فعال شد'); load();
        } }, s.active ? 'خاموش' : 'روشن'),
        ' ',
        h('button', { class: 'ghost', onclick: async () => {
          const name = prompt('نام جدید:', s.name);
          if (!name) return;
          await api('PATCH', `/servers/${s.id}`, { name: name.trim() });
          load();
        } }, 'ویرایش'),
        ' ',
        h('button', { class: 'ghost', onclick: () => { navigator.clipboard.writeText(s.link); toast('لینک کپی شد'); } }, 'کپی'),
        ' ',
        h('button', { class: 'danger', onclick: async () => {
          if (!confirm('حذف این سرور؟')) return;
          await api('DELETE', `/servers/${s.id}`);
          toast('حذف شد'); load();
        } }, 'حذف'),
      ),
    ));
    box.replaceChildren(
      h('p', { class: 'muted' }, `${(r.servers || []).length} سرور`),
      table(['نام', 'لینک', 'منبع', 'وضعیت', 'ترتیب', ''], rows),
    );
  };

  const form = h('form', { class: 'panel', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    try {
      const r = await api('POST', '/servers', {
        name: f.get('name') || undefined,
        links: f.get('links'),
      });
      toast(`${r.added} اضافه شد` + (r.duplicates ? ` / ${r.duplicates} تکراری` : ''));
      e.target.reset();
      load();
    } catch (err) { toast(err.message); }
  } },
    h('h2', {}, 'افزودن سرور / کانفیگ'),
    h('p', { class: 'muted' }, 'یک یا چند لینک vless:// vmess:// trojan:// ss:// — هر خط یک کانفیگ'),
    h('label', {}, 'نام (اختیاری، برای تک‌لینک)', h('input', { name: 'name', placeholder: '🇮🇹 ایتالیا • VLESS' })),
    h('label', {}, 'لینک‌ها', h('textarea', { name: 'links', required: true, rows: '5', placeholder: 'vless://...\nvmess://...' })),
    h('div', { class: 'row' }, h('button', { class: 'primary', type: 'submit' }, 'افزودن')),
  );

  view.replaceChildren(form, box);
  await load();
}

async function renderSubs(view) {
  const box = h('div');
  const load = async () => {
    const r = await api('GET', '/subscriptions');
    const rows = (r.subscriptions || []).map((s) => h('tr', {},
      h('td', {}, s.name),
      h('td', { class: 'mono', title: s.url }, String(s.url || '').slice(0, 40) + '…'),
      h('td', {}, s.servers ?? 0),
      h('td', {}, fmt(s.last_fetched_at || s.created_at)),
      h('td', {}, s.last_status || '—'),
      h('td', {},
        h('button', { class: 'ok', onclick: async () => {
          try {
            const res = await api('POST', `/subscriptions/${s.id}/refresh`);
            toast(`رفرش: ${res.added ?? 0} جدید`);
            load();
          } catch (err) { toast(err.message); }
        } }, 'رفرش'),
        ' ',
        h('button', { class: 'ghost', onclick: () => { navigator.clipboard.writeText(s.url); toast('URL کپی شد'); } }, 'کپی'),
        ' ',
        h('button', { class: 'danger', onclick: async () => {
          if (!confirm('حذف ساب و سرورهای وابسته؟')) return;
          await api('DELETE', `/subscriptions/${s.id}`);
          toast('حذف شد'); load();
        } }, 'حذف'),
      ),
    ));
    box.replaceChildren(
      h('p', { class: 'muted' }, `${(r.subscriptions || []).length} سابسکریپشن`),
      table(['نام', 'آدرس', 'سرورها', 'زمان', 'وضعیت', ''], rows),
    );
  };

  const form = h('form', { class: 'panel', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    try {
      const r = await api('POST', '/subscriptions', {
        name: String(f.get('name') || '').trim(),
        url: String(f.get('url') || '').trim(),
      });
      toast('ساب اضافه و همگام شد');
      e.target.reset();
      load();
    } catch (err) { toast(err.message); }
  } },
    h('h2', {}, 'افزودن سابسکریپشن'),
    h('p', { class: 'muted' }, 'لینک ساب (https://...) — کانفیگ‌ها بعد از افزودن همگام می‌شوند'),
    h('label', {}, 'نام نمایشی', h('input', { name: 'name', required: true, placeholder: 'Veilora / Freesocks' })),
    h('label', {}, 'آدرس ساب', h('input', { name: 'url', required: true, placeholder: 'https://example.com/sub/xxxx' })),
    h('div', { class: 'row' }, h('button', { class: 'primary', type: 'submit' }, 'افزودن و همگام‌سازی')),
  );

  view.replaceChildren(form, box);
  await load();
}


async function renderVersions(view) {
  const r = await api('GET', '/versions');
  const form = h('form', { class: 'panel', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    await api('POST', '/versions', {
      version: f.get('version'), version_code: Number(f.get('code')),
      download_url: f.get('url'), notes: f.get('notes') || '', mandatory: f.get('mandatory') === 'on',
    });
    toast('ثبت شد'); showTab('versions');
  } },
    h('h2', {}, 'ثبت نسخه'),
    h('div', { class: 'row' },
      h('label', {}, 'version', h('input', { name: 'version', required: true, placeholder: '1.4.9' })),
      h('label', {}, 'code', h('input', { name: 'code', type: 'number', required: true })),
      h('label', {}, 'download_url', h('input', { name: 'url', required: true })),
      h('label', {}, 'یادداشت', h('input', { name: 'notes' })),
      h('label', {}, h('input', { name: 'mandatory', type: 'checkbox' }), ' اجباری'),
    ),
    h('button', { class: 'primary', type: 'submit' }, 'ثبت'),
  );
  view.replaceChildren(form, table(['نسخه', 'code', 'اجباری', 'لینک', ''],
    r.versions.map((v) => h('tr', {}, h('td', {}, v.version), h('td', {}, v.version_code),
      h('td', {}, v.mandatory ? 'بله' : 'خیر'), h('td', {}, v.download_url)))));
}

async function renderCrashes(view) {
  const r = await api('GET', '/crashes');
  view.replaceChildren(
    h('div', { class: 'row' }, h('button', { class: 'danger', onclick: async () => { await api('DELETE', '/crashes'); toast('پاک شد'); showTab('crashes'); } }, 'پاک‌سازی')),
    table(['زمان', 'نسخه', 'اندروید', 'دستگاه', 'trace'],
      (r.crashes || []).map((c) => h('tr', {}, h('td', {}, fmt(c.at)), h('td', {}, c.app_version), h('td', {}, c.android),
        h('td', {}, c.device), h('td', { class: 'mono' }, String(c.trace || '').slice(0, 80))))),
  );
}

async function renderAnalytics(view) {
  const s = await api('GET', '/stats');
  // reuse store analytics if exists
  let extra = null;
  try { extra = await api('GET', '/analytics'); } catch (_) {}
  view.replaceChildren(
    h('div', { class: 'grid' },
      card('درآمد ۳۰ روز', toman(s.revenue_30d), 'primary'),
      card('تست کل', s.trials_total),
      card('خریداران پس از تست', s.trial_buyers, 'ok'),
      card('نرخ تبدیل', (s.trial_conversion_pct || 0) + '%'),
    ),
    extra ? h('div', { class: 'panel', style: 'margin-top:16px' }, h('pre', { class: 'mono' }, JSON.stringify(extra, null, 2))) : null,
  );
}

async function renderLogs(view) {
  const r = await api('GET', '/logs?limit=150');
  view.replaceChildren(table(['زمان', 'عامل', 'رویداد', 'جزئیات'],
    r.logs.map((l) => h('tr', {}, h('td', {}, fmt(l.at)), h('td', {}, l.actor), h('td', {}, l.action),
      h('td', { class: 'mono' }, JSON.stringify(l.detail).slice(0, 100))))));
}

async function renderSettings(view) {
  const r = await api('GET', '/settings');
  const s = r.settings;
  const keys = Object.keys(s);
  const form = h('form', { class: 'panel stack', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    const body = {};
    for (const k of keys) body[k] = f.get(k) || '';
    await api('PUT', '/settings', body);
    toast('ذخیره شد');
  } },
    h('h2', {}, 'تنظیمات فروشگاه و یکپارچه‌سازی'),
    ...keys.map((k) => h('label', {}, k, h('input', { name: k, value: s[k] || '', type: k.includes('token') ? 'password' : 'text' }))),
    h('button', { class: 'primary', type: 'submit' }, 'ذخیره'),
  );
  view.replaceChildren(form);
}

async function renderAccount(view) {
  const form = h('form', { class: 'panel', onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(e.target);
    await api('POST', '/password', { current: f.get('current'), next: f.get('next') });
    toast('رمز عوض شد'); e.target.reset();
  } },
    h('h2', {}, 'تغییر رمز'),
    h('label', {}, 'رمز فعلی', h('input', { name: 'current', type: 'password', required: true })),
    h('label', {}, 'رمز جدید (حداقل ۱۰ کاراکتر)', h('input', { name: 'next', type: 'password', required: true, minlength: '10' })),
    h('button', { class: 'primary', type: 'submit' }, 'ذخیره'),
  );
  view.replaceChildren(form);
}

function logout(callApi = true) {
  token = ''; localStorage.removeItem(tokenKey);
  $('#shell').classList.add('hidden');
  $('#login').classList.remove('hidden');
}

function enterApp() {
  $('#login').classList.add('hidden');
  $('#shell').classList.remove('hidden');
  showTab(current);
  setInterval(() => { $('#clock').textContent = new Date().toLocaleString('fa-IR'); }, 1000);
}

let setupToken = '';
$('#loginForm').onsubmit = async (e) => {
  e.preventDefault();
  $('#loginError').textContent = '';
  const f = new FormData(e.target);
  try {
    const body = { username: f.get('username'), password: f.get('password') };
    const otp = f.get('otp'); if (otp) body.otp = otp;
    const r = await fetch('/admin/api/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }).then((x) => x.json());
    if (!r.ok) {
      if (r.code === 'otp_required') {
        $('#otpRow').classList.remove('hidden');
        const s2 = document.getElementById('setup2fa'); if (s2) s2.classList.add('hidden');
        throw new Error('کد دو مرحله‌ای لازم است');
      }
      if (r.code === 'totp_setup_required' && r.setup_token) {
        setupToken = r.setup_token;
        $('#otpRow').classList.add('hidden');
        const s2 = document.getElementById('setup2fa'); if (s2) s2.classList.remove('hidden');
        const s = await fetch('/admin/api/2fa/setup', {
          method: 'POST',
          headers: { 'Authorization': 'Bearer ' + setupToken, 'Content-Type': 'application/json' },
          body: '{}',
        }).then((x) => x.json());
        if (!s.ok) throw new Error(s.message || 'ساخت کلید ۲FA ناموفق');
        const sec = document.getElementById('setupSecret'); if (sec) sec.textContent = 'Secret: ' + s.secret;
        const a = document.getElementById('setupUri'); if (a) { a.href = s.uri; a.textContent = 'لینک otpauth'; }
        throw new Error('۲FA را فعال کنید، سپس کد را وارد نمایید');
      }
      throw new Error(r.message || 'ورود ناموفق');
    }
    token = r.token; localStorage.setItem(tokenKey, token); enterApp();
  } catch (err) { $('#loginError').textContent = err.message; }
};

document.getElementById('setupEnableBtn') && document.getElementById('setupEnableBtn').addEventListener('click', async () => {
  $('#loginError').textContent = '';
  try {
    const otpEl = document.querySelector('[name=setup_otp]');
    const otp = otpEl && otpEl.value ? otpEl.value.trim() : '';
    if (!otp) throw new Error('کد ۶ رقمی را وارد کنید');
    const r = await fetch('/admin/api/2fa/enable', {
      method: 'POST',
      headers: { 'Authorization': 'Bearer ' + setupToken, 'Content-Type': 'application/json' },
      body: JSON.stringify({ otp }),
    }).then((x) => x.json());
    if (!r.ok) throw new Error(r.message || 'فعال‌سازی ناموفق');
    token = r.token; localStorage.setItem(tokenKey, token); enterApp();
  } catch (err) { $('#loginError').textContent = err.message; }
});

$('#logout').onclick = () => logout();
if (token) enterApp();
