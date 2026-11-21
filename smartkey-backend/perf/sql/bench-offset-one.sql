-- one OFFSET measurement: expects :box and :off, runs the query three times, prints only the last (warm cache)
\o /dev/null
explain (analyze, buffers) select * from device_events where key_box_id = :'box' order by occurred_at desc, id desc limit 50 offset :off;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' order by occurred_at desc, id desc limit 50 offset :off;
\o
\echo
\echo === OFFSET all events, offset :off
explain (analyze, buffers) select * from device_events where key_box_id = :'box' order by occurred_at desc, id desc limit 50 offset :off;
