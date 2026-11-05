import { buildApp } from './app.ts';
import { config } from './config.ts';
import { migrate, pool } from './db.ts';
import { syncSubscription } from './subscription.ts';

await migrate();
const app = await buildApp();

// Keep subscription-sourced servers fresh.
const timer = setInterval(async () => {
  try {
    const subs = await pool.query<{ id: number }>('SELECT id FROM subscriptions');
    for (const s of subs.rows) await syncSubscription(s.id).catch((e) => app.log.warn({ id: s.id, err: String(e) }, 'subscription sync failed'));
  } catch (e) { app.log.error(e); }
}, config.subRefreshMinutes * 60_000);
timer.unref();

const stop = async () => { clearInterval(timer); await app.close(); await pool.end(); process.exit(0); };
process.on('SIGTERM', stop);
process.on('SIGINT', stop);

await app.listen({ port: config.port, host: config.host });
