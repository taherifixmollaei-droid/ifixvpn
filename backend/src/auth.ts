import type { FastifyReply, FastifyRequest } from 'fastify';
import { config } from './config.ts';
import { verifyJwt, type Claims } from './lib/jwt.ts';

declare module 'fastify' {
  interface FastifyRequest { claims?: Claims }
}

export function fail(reply: FastifyReply, status: number, code: string, message: string) {
  return reply.code(status).send({ ok: false, code, message });
}

const bearer = (req: FastifyRequest) => {
  const h = req.headers.authorization;
  return h?.startsWith('Bearer ') ? h.slice(7).trim() : '';
};

export async function requireDevice(req: FastifyRequest, reply: FastifyReply) {
  const c = verifyJwt(bearer(req), config.jwtSecret);
  if (!c || c.typ !== 'device') return fail(reply, 401, 'invalid_token', 'نشست نامعتبر است');
  req.claims = c;
}

export async function requireAdmin(req: FastifyRequest, reply: FastifyReply) {
  const c = verifyJwt(bearer(req), config.jwtSecret);
  if (!c || c.typ !== 'admin') return fail(reply, 401, 'unauthorized', 'ورود لازم است');
  req.claims = c;
}

export const bearerToken = bearer;


/** Full admin OR short-lived setup token (only for forcing 2FA enrollment). */
export async function requireAdminOrSetup(req: FastifyRequest, reply: FastifyReply) {
  const c = verifyJwt(bearer(req), config.jwtSecret);
  if (!c || (c.typ !== 'admin' && c.typ !== 'admin_setup')) {
    return fail(reply, 401, 'unauthorized', 'ورود لازم است');
  }
  req.claims = c;
}
