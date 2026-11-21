-- OFFSET benchmark on the heavy box (about 600k rows); every depth is measured warm
\set box 00000000-0000-0000-0000-000000000001
\set alert_types '''TAMPER'',''POWER_LOST'',''BATTERY_LOW'',''UNAUTHORIZED_DOOR_OPEN'',''DEVICE_OFFLINE'',''COMMAND_FAILED'',''ACCESS_LOCKED_OUT'',''KEY_NOT_RETURNED'',''KEY_STATE_CONFLICT'',''UNLOCK_UNCONFIRMED'',''DEVICE_MESSAGE_REJECTED'',''BACKUP_CODE_USED'',''SLOT_STATE_RECONCILED'''
\echo ##### OFFSET BENCHMARK #####
select count(*) as rows_in_box from device_events where key_box_id = :'box';
select count(*) as alert_rows_in_box from device_events where key_box_id = :'box' and type in (:alert_types);
\set off 0
\i bench-offset-one.sql
\set off 1000
\i bench-offset-one.sql
\set off 50000
\i bench-offset-one.sql
\set off 300000
\i bench-offset-one.sql
\set off 590000
\i bench-offset-one.sql
\set off 0
\i bench-offset-alerts-one.sql
\set off 1000
\i bench-offset-alerts-one.sql
\set off 10000
\i bench-offset-alerts-one.sql
\set off 25000
\i bench-offset-alerts-one.sql
