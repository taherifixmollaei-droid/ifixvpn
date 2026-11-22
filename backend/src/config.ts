function required(name: string): string {
  const v = process.env[name];
  if (!v) throw new Error(`Missing env ${name}`);
  return v;
}

const jwtSecret = required('JWT_SECRET');
if (jwtSecret.length < 32) throw new Error('JWT_SECRET must be at least 32 characters');

export const config = {
  port: Number(process.env.PORT ?? 8080),
  host: process.env.HOST ?? '127.0.0.1',
  databaseUrl: required('DATABASE_URL'),
  jwtSecret,
  deviceTokenTtlSec: Number(process.env.DEVICE_TOKEN_TTL_HOURS ?? 12) * 3600,
  deviceTokenMaxAgeSec: 30 * 86400,   // refresh accepts an expired token up to this age; the DB is still the authority
  adminTokenTtlSec: 8 * 3600,
  subRefreshMinutes: Number(process.env.SUB_REFRESH_MINUTES ?? 30),
  publicUrl: (process.env.PUBLIC_URL ?? '').replace(/\/+$/, ''),
  // extra browser origins allowed to call the API (e.g. a store on Vercel), comma-separated
  corsOrigins: (process.env.CORS_ORIGINS ?? '').split(',').map((s) => s.trim().replace(/\/+$/, '')).filter(Boolean),
  telegramToken: process.env.TELEGRAM_BOT_TOKEN ?? '',
  telegramChat: process.env.TELEGRAM_CHAT_ID ?? '',
  zarinpalMerchant: process.env.ZARINPAL_MERCHANT_ID ?? '',        // empty = gateway disabled
};
