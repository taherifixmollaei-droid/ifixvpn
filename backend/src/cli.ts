import { migrate, pool } from './db.ts';
import { hashPassword } from './lib/password.ts';

const [cmd, user, pass] = process.argv.slice(2);
if (cmd !== 'create-admin' || !user || !pass) {
  console.error('usage: node dist/cli.js create-admin <username> <password>');
  process.exit(2);
}
if (pass.length < 10) { console.error('password must be at least 10 characters'); process.exit(2); }

await migrate();
await pool.query(
  'INSERT INTO admins (username, password_hash) VALUES ($1,$2) ON CONFLICT (username) DO UPDATE SET password_hash = EXCLUDED.password_hash',
  [user, await hashPassword(pass)]);
console.log(`admin "${user}" saved`);
await pool.end();
