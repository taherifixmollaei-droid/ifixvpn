\set ON_ERROR_STOP 1
\pset format unaligned
\pset tuples_only on
TRUNCATE licenses, devices RESTART IDENTITY CASCADE;
INSERT INTO licenses (key, max_devices, duration_days) VALUES ('AAAA-BBBB-CCCC-DDDD', 2, 30), ('REVK-REVK-REVK-REVK', 1, NULL), ('EXPI-EXPI-EXPI-EXPI', 1, NULL);
UPDATE licenses SET status='revoked' WHERE key='REVK-REVK-REVK-REVK';
UPDATE licenses SET expires_at = now() - interval '1 day' WHERE key='EXPI-EXPI-EXPI-EXPI';

CREATE TEMP TABLE results (n int, got text);
CREATE OR REPLACE FUNCTION pg_temp.expect(n int, got text, want text) RETURNS void LANGUAGE plpgsql AS $f$
BEGIN INSERT INTO results VALUES (n, got); IF got IS DISTINCT FROM want THEN RAISE EXCEPTION 'case % FAILED: got % want %', n, got, want; END IF; END $f$;

SELECT pg_temp.expect(1, (SELECT code FROM ifix_activate('NOPE','d1','Pixel','1.0')), 'invalid_license');
SELECT pg_temp.expect(2, (SELECT code FROM ifix_activate('REVK-REVK-REVK-REVK','d1','Pixel','1.0')), 'revoked');
SELECT pg_temp.expect(3, (SELECT code FROM ifix_activate('EXPI-EXPI-EXPI-EXPI','d1','Pixel','1.0')), 'expired');
-- first activation sets expiry ~30 days out
SELECT pg_temp.expect(4, (SELECT code FROM ifix_activate('AAAA-BBBB-CCCC-DDDD','d1','Pixel','1.0')), 'ok');
SELECT pg_temp.expect(5, (SELECT (expires_at > now() + interval '29 days' AND expires_at < now() + interval '31 days')::text FROM licenses WHERE key='AAAA-BBBB-CCCC-DDDD'), 'true');
-- re-activating same device is idempotent and doesn't consume a slot
SELECT pg_temp.expect(6, (SELECT devices_used::text FROM ifix_activate('AAAA-BBBB-CCCC-DDDD','d1','Pixel','1.1')), '1');
SELECT pg_temp.expect(7, (SELECT code FROM ifix_activate('AAAA-BBBB-CCCC-DDDD','d2','Galaxy','1.0')), 'ok');
-- third device hits the limit
SELECT pg_temp.expect(8, (SELECT code FROM ifix_activate('AAAA-BBBB-CCCC-DDDD','d3','Xiaomi','1.0')), 'device_limit');
-- expiry must not move on later activations
SELECT pg_temp.expect(9, (SELECT (count(*))::text FROM licenses WHERE key='AAAA-BBBB-CCCC-DDDD' AND expires_at < now() + interval '31 days'), '1');
-- revoke d2 -> frees a slot for d3, d2 can no longer activate/check
UPDATE devices SET revoked = true WHERE device_id='d2';
SELECT pg_temp.expect(10, (SELECT code FROM ifix_activate('AAAA-BBBB-CCCC-DDDD','d2','Galaxy','1.0')), 'device_revoked');
SELECT pg_temp.expect(11, (SELECT code FROM ifix_activate('AAAA-BBBB-CCCC-DDDD','d3','Xiaomi','1.0')), 'ok');
-- ifix_check
SELECT pg_temp.expect(12, (SELECT code FROM ifix_check(1,'d1')), 'ok');
SELECT pg_temp.expect(13, (SELECT code FROM ifix_check(1,'d2')), 'device_revoked');
SELECT pg_temp.expect(14, (SELECT code FROM ifix_check(1,'unknown')), 'device_revoked');
UPDATE licenses SET status='revoked' WHERE id=1;
SELECT pg_temp.expect(15, (SELECT code FROM ifix_check(1,'d1')), 'revoked');
UPDATE licenses SET status='active', expires_at = now() - interval '1 second' WHERE id=1;
SELECT pg_temp.expect(16, (SELECT code FROM ifix_check(1,'d1')), 'expired');
SELECT pg_temp.expect(17, (SELECT code FROM ifix_check(999,'d1')), 'invalid_license');
SELECT 'ALL ' || count(*) || ' LICENSE CASES PASSED' FROM results;
