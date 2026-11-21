-- keyset benchmark on the heavy box, same depths as the OFFSET benchmark (the page starts at position :pos)
\set box 00000000-0000-0000-0000-000000000001
\set alert_types '''TAMPER'',''POWER_LOST'',''BATTERY_LOW'',''UNAUTHORIZED_DOOR_OPEN'',''DEVICE_OFFLINE'',''COMMAND_FAILED'',''ACCESS_LOCKED_OUT'',''KEY_NOT_RETURNED'',''KEY_STATE_CONFLICT'',''UNLOCK_UNCONFIRMED'',''DEVICE_MESSAGE_REJECTED'',''BACKUP_CODE_USED'',''SLOT_STATE_RECONCILED'''
\echo ##### KEYSET BENCHMARK #####
\i bench-first-page.sql
\set pos 1000
\set prev 999
\i bench-keyset-one.sql
\set pos 50000
\set prev 49999
\i bench-keyset-one.sql
\set pos 300000
\set prev 299999
\i bench-keyset-one.sql
\set pos 590000
\set prev 589999
\i bench-keyset-one.sql
\set pos 1000
\set prev 999
\i bench-keyset-alerts-one.sql
\set pos 10000
\set prev 9999
\i bench-keyset-alerts-one.sql
\set pos 25000
\set prev 24999
\i bench-keyset-alerts-one.sql
