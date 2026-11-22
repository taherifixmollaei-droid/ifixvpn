import Fastify from 'fastify';
import helmet from '@fastify/helmet';
import rateLimit from '@fastify/rate-limit';
import fastifyStatic from '@fastify/static';
import { fileURLToPath } from 'node:url';
import { clientRoutes } from './routes/client.ts';
import { adminRoutes } from './routes/admin.ts';
import { storeRoutes } from './routes/store.ts';
import { crashPublicRoutes } from './routes/ops.ts';
import { baseUrl } from './lib/orders.ts';
import { config } from './config.ts';

export async function buildApp() {
  const app = Fastify({
    logger: { level: process.env.LOG_LEVEL ?? 'info', redact: ['req.headers.authorization'] },
    trustProxy: true,           // behind Nginx; real client IP comes from X-Forwarded-For
    bodyLimit: 1024 * 1024,
  });

  await app.register(helmet, { crossOriginResourcePolicy: { policy: 'cross-origin' }, contentSecurityPolicy: { directives: { defaultSrc: ["'self'"], styleSrc: ["'self'"], scriptSrc: ["'self'"], imgSrc: ["'self'", 'data:'], connectSrc: ["'self'"] } } });
  await app.register(rateLimit, { global: true, max: 120, timeWindow: '1 minute' });

  // CORS: strict allowlist (no wildcard subdomains)
  const CORS_ALLOW = new Set([
    'https://mobile.kanganifix.com',
    'https://shop.kanganifix.com',
    'https://ifixvpn-store.vercel.app',
    ...(config.publicUrl ? [config.publicUrl] : []),
    ...config.corsOrigins,
  ]);
  app.addHook('onRequest', async (req, reply) => {
    const origin = String(req.headers.origin || '');
    if (origin && CORS_ALLOW.has(origin)) {
      reply.header('Access-Control-Allow-Origin', origin);
      reply.header('Access-Control-Allow-Credentials', 'true');
      reply.header('Access-Control-Allow-Headers', 'Content-Type, Authorization');
      reply.header('Access-Control-Allow-Methods', 'GET,POST,PUT,DELETE,OPTIONS');
      reply.header('Vary', 'Origin');
    }
    if (req.method === 'OPTIONS') {
      return reply.code(204).send();
    }
  });

  app.setErrorHandler((err, _req, reply) => {
    const status = err.statusCode ?? 500;
    if (status >= 500) app.log.error(err);
    const code = err.validation ? 'bad_request' : status === 429 ? 'rate_limited' : status >= 500 ? 'server_error' : 'error';
    const message = err.validation ? 'درخواست نامعتبر است' : status === 429 ? 'تعداد درخواست‌ها زیاد است' : status >= 500 ? 'خطای داخلی سرور' : err.message;
    reply.code(status).send({ ok: false, code, message });
  });
  app.setNotFoundHandler((_req, reply) => reply.code(404).send({ ok: false, code: 'not_found', message: 'پیدا نشد' }));

  app.get('/robots.txt', { config: { rateLimit: false } }, async (req, reply) =>
    reply.type('text/plain').send(`User-agent: *\nDisallow: /admin/\nDisallow: /api/\nSitemap: ${baseUrl(req)}/sitemap.xml\n`));
  app.get('/sitemap.xml', { config: { rateLimit: false } }, async (req, reply) => {
    const b = baseUrl(req);
    const urls = ['/', '/terms.html', '/privacy.html', '/refund.html'].map((u) => `<url><loc>${b}${u}</loc></url>`).join('');
    return reply.type('application/xml').send(`<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${urls}</urlset>`);
  });

  app.get('/healthz', { config: { rateLimit: false } }, async () => ({ ok: true }));

  await app.register(clientRoutes, { prefix: '/api/v1' });
  await app.register(storeRoutes, { prefix: '/api/v1' });
  await app.register(crashPublicRoutes, { prefix: '/api/v1' });
  await app.register(adminRoutes, { prefix: '/admin/api' });
  await app.register(fastifyStatic, {
    root: fileURLToPath(new URL('../public/admin/', import.meta.url)),
    prefix: '/admin/', wildcard: false, index: 'index.html',
  });
  app.get('/admin', async (_req, reply) => reply.redirect('/admin/'));
  // Public storefront at the site root (static files; all dynamic data comes from /api/v1/store/*).
  await app.register(fastifyStatic, {
    root: fileURLToPath(new URL('../public/store/', import.meta.url)),
    prefix: '/', wildcard: true, index: 'index.html', decorateReply: false,
  });
  return app;
}
