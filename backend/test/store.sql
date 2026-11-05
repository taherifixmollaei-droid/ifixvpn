\set ON_ERROR_STOP 1
\pset format unaligned
\pset tuples_only on
TRUNCATE orders, plans, licenses, devices RESTART IDENTITY CASCADE;

INSERT INTO plans (name, price, duration_days, max_devices) VALUES ('p30', 100000, 30, 2);
INSERT INTO orders (public_id, plan_id, plan_name, amount, duration_days, max_devices, contact, method)
  VALUES ('ord-new-1', 1, 'p30', 100000, 30, 2, '@tester', 'card'),
         ('ord-new-2', 1, 'p30', 100000, 30, 2, '@tester', 'card'),
         ('ord-rej',   1, 'p30', 100000, 30, 2, '@tester', 'card');
UPDATE orders SET status='rejected' WHERE public_id='ord-rej';

CREATE TEMP TABLE results (n int, got text);
CREATE OR REPLACE FUNCTION pg_temp.expect(n int, got text, want text) RETURNS void LANGUAGE plpgsql AS $f$
BEGIN INSERT INTO results VALUES (n, got); IF got IS DISTINCT FROM want THEN RAISE EXCEPTION 'case % FAILED: got % want %', n, got, want; END IF; END $f$;

-- 1-4 new license
SELECT pg_temp.expect(1, (SELECT code FROM ifix_fulfill_order(1,'NEWK-NEWK-NEWK-0001')), 'ok');
SELECT pg_temp.expect(2, (SELECT max_devices||'/'||duration_days||'/'||coalesce(expires_at::text,'unstarted') FROM licenses WHERE key='NEWK-NEWK-NEWK-0001'), '2/30/unstarted');
SELECT pg_temp.expect(3, (SELECT status FROM orders WHERE id=1), 'paid');
-- idempotent: second call returns the same key and creates nothing
SELECT pg_temp.expect(4, (SELECT code||':'||license_key FROM ifix_fulfill_order(1,'SHOULD-NOT-BE-USED')), 'already_paid:NEWK-NEWK-NEWK-0001');
SELECT pg_temp.expect(5, (SELECT count(*)::text FROM licenses), '1');
-- rejected orders can't be fulfilled; unknown order
SELECT pg_temp.expect(6, (SELECT code FROM ifix_fulfill_order(3,'X')), 'bad_status');
SELECT pg_temp.expect(7, (SELECT code FROM ifix_fulfill_order(999,'X')), 'not_found');

-- renew a never-activated license: duration grows, no new license
INSERT INTO orders (public_id, plan_id, plan_name, amount, duration_days, max_devices, method, renew_license_id)
  VALUES ('ord-ren-1', 1, 'p30', 1, 30, 3, 'card', 1);
SELECT pg_temp.expect(8, (SELECT code FROM ifix_fulfill_order(4,'UNUSED')), 'ok');
SELECT pg_temp.expect(9, (SELECT duration_days||'/'||max_devices FROM licenses WHERE id=1), '60/3');

-- renew an active license: extends from its current expiry
SELECT code FROM ifix_activate('NEWK-NEWK-NEWK-0001','dev1','n','1');
UPDATE licenses SET expires_at = now() + interval '10 days' WHERE id=1;
INSERT INTO orders (public_id, plan_id, plan_name, amount, duration_days, max_devices, method, renew_license_id)
  VALUES ('ord-ren-2', 1, 'p30', 1, 30, 1, 'card', 1);
SELECT pg_temp.expect(10, (SELECT code FROM ifix_fulfill_order(5,'UNUSED')), 'ok');
SELECT pg_temp.expect(11, (SELECT (expires_at > now()+interval '39 days 23 hours' AND expires_at < now()+interval '40 days 1 hour')::text FROM licenses WHERE id=1), 'true');
SELECT pg_temp.expect(12, (SELECT max_devices::text FROM licenses WHERE id=1), '3');   -- never lowered by a smaller plan

-- renew an EXPIRED license: extends from now, and the device can validate again
UPDATE licenses SET expires_at = now() - interval '5 days' WHERE id=1;
SELECT pg_temp.expect(13, (SELECT code FROM ifix_check(1,'dev1')), 'expired');
INSERT INTO orders (public_id, plan_id, plan_name, amount, duration_days, max_devices, method, renew_license_id)
  VALUES ('ord-ren-3', 1, 'p30', 1, 30, 1, 'card', 1);
SELECT pg_temp.expect(14, (SELECT code FROM ifix_fulfill_order(6,'UNUSED')), 'ok');
SELECT pg_temp.expect(15, (SELECT (expires_at > now()+interval '29 days' AND expires_at < now()+interval '31 days')::text FROM licenses WHERE id=1), 'true');
SELECT pg_temp.expect(16, (SELECT code FROM ifix_check(1,'dev1')), 'ok');

-- a revoked license is never silently revived by a payment
UPDATE licenses SET status='revoked' WHERE id=1;
INSERT INTO orders (public_id, plan_id, plan_name, amount, duration_days, max_devices, method, renew_license_id)
  VALUES ('ord-ren-4', 1, 'p30', 1, 30, 1, 'card', 1);
SELECT pg_temp.expect(17, (SELECT code FROM ifix_fulfill_order(7,'UNUSED')), 'license_revoked');
SELECT pg_temp.expect(18, (SELECT status FROM orders WHERE id=7), 'pending');

-- late payment on an expired (not rejected) order still delivers
UPDATE orders SET status='expired' WHERE id=2;
SELECT pg_temp.expect(19, (SELECT code FROM ifix_fulfill_order(2,'NEWK-NEWK-NEWK-0002')), 'ok');

-- plan deletion keeps order history
DELETE FROM plans WHERE id=1;
SELECT pg_temp.expect(20, (SELECT plan_name FROM orders WHERE id=1), 'p30');

SELECT 'ALL ' || count(*) || ' STORE CASES PASSED' FROM results;
