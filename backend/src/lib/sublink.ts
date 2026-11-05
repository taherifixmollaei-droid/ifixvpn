export interface ParsedServer { name: string; link: string }

const PROTOCOLS = ['vless://', 'vmess://', 'trojan://', 'ss://'];

function tryBase64(text: string): string | null {
  const t = text.trim().replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
  if (!t || !/^[A-Za-z0-9+/]+=*$/.test(t)) return null;
  try {
    const out = Buffer.from(t, 'base64').toString('utf8');
    return PROTOCOLS.some((p) => out.includes(p)) ? out : null;
  } catch { return null; }
}

function nameOf(link: string): string | null {
  try {
    if (link.startsWith('vmess://')) {
      const j = JSON.parse(Buffer.from(link.slice(8), 'base64').toString('utf8'));
      if (!j.add || !j.id || !j.port) return null;
      return String(j.ps || `${j.add}:${j.port}`);
    }
    const u = new URL(link);
    if (!u.hostname && !link.startsWith('ss://')) return null;
    if (link.startsWith('vless://') && !u.username) return null;
    if (link.startsWith('trojan://') && !u.username) return null;
    const frag = u.hash ? decodeURIComponent(u.hash.slice(1)) : '';
    return frag || (u.hostname ? `${u.hostname}:${u.port || ''}` : link.slice(5, 20));
  } catch { return null; }
}

/** Accepts plain text (one link per line), or a base64 subscription body. Drops unsupported/invalid lines and duplicates. */
export function parseLinks(text: string): ParsedServer[] {
  const body = text.includes('://') ? text : (tryBase64(text) ?? text);
  const seen = new Set<string>();
  const out: ParsedServer[] = [];
  for (const raw of body.split(/[\r\n]+/)) {
    const link = raw.trim();
    if (!PROTOCOLS.some((p) => link.startsWith(p)) || seen.has(link)) continue;
    const name = nameOf(link);
    if (!name) continue;
    seen.add(link);
    out.push({ name: name.slice(0, 120), link });
  }
  return out;
}
