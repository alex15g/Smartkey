-- one keyset measurement on the alert list, page that starts at position :pos (cursor row = :prev)
select occurred_at as cur_at, id as cur_id from device_events
 where key_box_id = :'box' and type in (:alert_types) order by occurred_at desc, id desc offset :prev limit 1 \gset
\o /dev/null
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) and (occurred_at < :'cur_at' or (occurred_at = :'cur_at' and id < :'cur_id')) order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) and (occurred_at < :'cur_at' or (occurred_at = :'cur_at' and id < :'cur_id')) order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) and (occurred_at, id) < (:'cur_at', :'cur_id') order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) and (occurred_at, id) < (:'cur_at', :'cur_id') order by occurred_at desc, id desc limit 50;
\o
\echo
\echo === KEYSET alerts only (OR form, as in findAlertsBefore) at position :pos
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) and (occurred_at < :'cur_at' or (occurred_at = :'cur_at' and id < :'cur_id')) order by occurred_at desc, id desc limit 50;
\echo
\echo === KEYSET alerts only (row value form, as in findAlertsBefore after P-1) at position :pos
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) and (occurred_at, id) < (:'cur_at', :'cur_id') order by occurred_at desc, id desc limit 50;
