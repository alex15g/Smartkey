-- one OFFSET measurement on the alert list: expects :box, :alert_types and :off
\o /dev/null
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) order by occurred_at desc, id desc limit 50 offset :off;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) order by occurred_at desc, id desc limit 50 offset :off;
\o
\echo
\echo === OFFSET alerts only, offset :off
explain (analyze, buffers) select * from device_events where key_box_id = :'box' and type in (:alert_types) order by occurred_at desc, id desc limit 50 offset :off;
