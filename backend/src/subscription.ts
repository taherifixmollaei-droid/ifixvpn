import { pool } from './db.ts';
import { assertPublicUrl } from './lib/netguard.ts';
import { parseLinks, type ParsedServer } from './lib/sublink.ts';

const MAX_BYTES = 2 * 1024 * 1024;

export async function fetchSubscription(url: string): Promise<ParsedServer[]> {
  const u = await assertPublicUrl(url);
  const res = await fetch(u, { redirect: 'error', signal: AbortSignal.timeout(15_000), headers: { 'user-agent': 'IFIXVPN-sync/1.0' } });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const buf = Buffer.from(await res.arrayBuffer());
  if (buf.length > MAX_BYTES) throw new Error('پاسخ ساب بیش از حد بزرگ است');
  const servers = parseLinks(buf.toString('utf8'));
  if (servers.length === 0) throw new Error('هیچ کانفیگ معتبری در ساب پیدا نشد');
  return servers;
}

/** Makes the servers of one subscription match the fetched list (manual servers are never touched). */
export async function syncSubscription(id: number): Promise<{ added: number; removed: number; total: number }> {
  const sub = await pool.query<{ url: string }>('SELECT url FROM subscriptions WHERE id = $1', [id]);
  if (!sub.rowCount) throw new Error('ساب پیدا نشد');
  try {
    const list = await fetchSubscription(sub.rows[0].url);
    const c = await pool.connect();
    try {
      await c.query('BEGIN');
      const del = await c.query('DELETE FROM servers WHERE source_id = $1 AND NOT (link = ANY($2::text[]))', [id, list.map((s) => s.link)]);
      let added = 0;
      for (const [i, s] of list.entries()) {
        const r = await c.query(
          'INSERT INTO servers (name, link, source_id, sort) VALUES ($1,$2,$3,$4) ON CONFLICT (link) DO UPDATE SET name = EXCLUDED.name WHERE servers.source_id = $3',
          [s.name, s.link, id, i]);
        added += r.rowCount ?? 0;
      }
      await c.query("UPDATE subscriptions SET last_fetched_at = now(), last_status = 'ok' WHERE id = $1", [id]);
      await c.query('COMMIT');
      return { added, removed: del.rowCount ?? 0, total: list.length };
    } catch (e) {
      await c.query('ROLLBACK'); throw e;
    } finally { c.release(); }
  } catch (e) {
    await pool.query('UPDATE subscriptions SET last_fetched_at = now(), last_status = $2 WHERE id = $1', [id, `خطا: ${(e as Error).message}`.slice(0, 200)]);
    throw e;
  }
}
