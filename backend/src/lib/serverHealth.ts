import net from "node:net";
import { pool } from "../db.ts";

/** Extract host:port from vless/vmess/trojan/ss share links (best-effort). */
export function hostPortFromLink(link: string): { host: string; port: number } | null {
  try {
    const u = new URL(link.trim());
    const host = u.hostname;
    let port = Number(u.port);
    if (!port) {
      if (u.protocol.startsWith("http")) port = u.protocol === "https:" ? 443 : 80;
      else port = 443;
    }
    if (!host || !port) return null;
    return { host, port };
  } catch {
    return null;
  }
}

export function tcpProbe(host: string, port: number, timeoutMs = 4000): Promise<boolean> {
  return new Promise((resolve) => {
    const sock = net.connect({ host, port });
    const done = (ok: boolean) => {
      try { sock.destroy(); } catch { /* */ }
      resolve(ok);
    };
    sock.setTimeout(timeoutMs);
    sock.once("connect", () => done(true));
    sock.once("timeout", () => done(false));
    sock.once("error", () => done(false));
  });
}

/**
 * Probe all active servers; mark success/failure.
 * Deletes servers that have been failing for >= 24h (or never OK and older than 24h with streak).
 */
export async function runServerHealthPass(log?: { info: Function; warn: Function }): Promise<{ checked: number; deleted: number }> {
  const r = await pool.query<{ id: number; link: string; last_ok_at: Date | null; created_at: Date; fail_streak: number }>(
    "SELECT id, link, last_ok_at, created_at, fail_streak FROM servers WHERE active ORDER BY id",
  );
  let deleted = 0;
  const now = Date.now();
  const dayMs = 24 * 3600_000;

  for (const row of r.rows) {
    const hp = hostPortFromLink(row.link);
    let ok = false;
    if (hp) {
      ok = await tcpProbe(hp.host, hp.port);
    }
    if (ok) {
      await pool.query(
        "UPDATE servers SET last_ok_at = now(), last_check_at = now(), fail_streak = 0, last_fail_at = NULL WHERE id = $1",
        [row.id],
      );
    } else {
      await pool.query(
        "UPDATE servers SET last_fail_at = now(), last_check_at = now(), fail_streak = fail_streak + 1 WHERE id = $1",
        [row.id],
      );
      const lastOk = row.last_ok_at ? new Date(row.last_ok_at).getTime() : null;
      const age = now - new Date(row.created_at).getTime();
      const deadFor24h =
        (lastOk !== null && now - lastOk >= dayMs && row.fail_streak + 1 >= 3) ||
        (lastOk === null && age >= dayMs && row.fail_streak + 1 >= 5);
      if (deadFor24h) {
        await pool.query("DELETE FROM servers WHERE id = $1", [row.id]);
        deleted++;
        log?.warn?.({ id: row.id }, "dead server deleted after 24h unhealthy");
      }
    }
  }
  log?.info?.({ checked: r.rowCount, deleted }, "server health pass");
  const left = await pool.query<{ n: number }>("SELECT count(*)::int AS n FROM servers WHERE active");
  if ((left.rows[0]?.n ?? 0) === 0) log?.warn?.({ active: 0 }, "warn_no_servers: zero active servers");
  return { checked: r.rowCount ?? 0, deleted };

}
