import { createHmac, timingSafeEqual } from 'node:crypto';

export type Claims = Record<string, unknown> & { iat: number; exp: number };

const enc = (v: unknown) => Buffer.from(JSON.stringify(v)).toString('base64url');
const HEADER = enc({ alg: 'HS256', typ: 'JWT' });

const mac = (data: string, secret: string) => createHmac('sha256', secret).update(data).digest();

export function signJwt(payload: Record<string, unknown>, secret: string, ttlSec: number, nowMs = Date.now()): string {
  const iat = Math.floor(nowMs / 1000);
  const body = enc({ ...payload, iat, exp: iat + ttlSec });
  const data = `${HEADER}.${body}`;
  return `${data}.${mac(data, secret).toString('base64url')}`;
}

export interface VerifyOpts { ignoreExp?: boolean; maxAgeSec?: number; nowMs?: number }

/** Returns claims or null. Only HS256 is accepted (no alg confusion / "none"). */
export function verifyJwt(token: string, secret: string, opts: VerifyOpts = {}): Claims | null {
  const parts = token.split('.');
  if (parts.length !== 3 || parts[0] !== HEADER) return null;
  const data = `${parts[0]}.${parts[1]}`;
  const given = Buffer.from(parts[2], 'base64url');
  const want = mac(data, secret);
  if (given.length !== want.length || !timingSafeEqual(given, want)) return null;
  let claims: Claims;
  try { claims = JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8')); } catch { return null; }
  if (typeof claims.iat !== 'number' || typeof claims.exp !== 'number') return null;
  const now = Math.floor((opts.nowMs ?? Date.now()) / 1000);
  if (!opts.ignoreExp && claims.exp <= now) return null;
  if (opts.maxAgeSec !== undefined && now - claims.iat > opts.maxAgeSec) return null;
  return claims;
}
