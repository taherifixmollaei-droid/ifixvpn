import { buildApp } from "./app.ts";
import { config } from "./config.ts";
import { migrate, pool } from "./db.ts";
import { syncSubscription } from "./subscription.ts";
import { runServerHealthPass } from "./lib/serverHealth.ts";

await migrate();
const app = await buildApp();

// Keep subscription-sourced servers fresh.
const timer = setInterval(async () => {
  try {
    const subs = await pool.query<{ id: number }>("SELECT id FROM subscriptions");
    for (const s of subs.rows) {
      await syncSubscription(s.id).catch((e) =>
        app.log.warn({ id: s.id, err: String(e) }, "subscription sync failed"),
      );
    }
  } catch (e) {
    app.log.error(e);
  }
}, config.subRefreshMinutes * 60_000);
timer.unref();

// TCP health of published servers; purge ones dead for 24h+
const healthTimer = setInterval(() => {
  runServerHealthPass(app.log).catch((e) =>
    app.log.warn({ err: String(e) }, "server health failed"),
  );
}, 30 * 60_000);
healthTimer.unref();
setTimeout(() => {
  runServerHealthPass(app.log).catch(() => {});
}, 20_000);

const stop = async () => {
  clearInterval(timer);
  clearInterval(healthTimer);
  await app.close();
  await pool.end();
  process.exit(0);
};
process.on("SIGTERM", stop);
process.on("SIGINT", stop);

await app.listen({ port: config.port, host: config.host });
