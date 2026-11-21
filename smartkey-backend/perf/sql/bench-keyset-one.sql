-- one keyset measurement for the page that starts at position :pos (the cursor is the row at :prev = :pos - 1)
-- the positioning query is not measured, it only finds the cursor values
select occurred_at as cur_at, id as cur_id from device_events
 where key_box_id = :'box' order by occurred_at desc, id desc offset :prev limit 1 \gset
\o /dev/null
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and (occurred_at < :'cur_at' or (occurred_at = :'cur_at' and id < :'cur_id')) order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and (occurred_at < :'cur_at' or (occurred_at = :'cur_at' and id < :'cur_id')) order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and (occurred_at, id) < (:'cur_at', :'cur_id') order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and (occurred_at, id) < (:'cur_at', :'cur_id') order by occurred_at desc, id desc limit 50;
\o
\echo
\echo === KEYSET (OR form, as written in DeviceEventRepository.findPageBefore) at position :pos
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and (occurred_at < :'cur_at' or (occurred_at = :'cur_at' and id < :'cur_id')) order by occurred_at desc, id desc limit 50;
\echo
\echo === KEYSET (row value form) at position :pos
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and (occurred_at, id) < (:'cur_at', :'cur_id') order by occurred_at desc, id desc limit 50;
