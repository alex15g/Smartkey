-- first page without a cursor (findByKeyBoxIdOrderByOccurredAtDescIdDesc), the same query for both strategies
\o /dev/null
explain (analyze, buffers) select * from device_events where key_box_id = :'box' order by occurred_at desc, id desc limit 50;
explain (analyze, buffers) select * from device_events where key_box_id = :'box' order by occurred_at desc, id desc limit 50;
\o
\echo
\echo === FIRST PAGE, no cursor (offset 0 and keyset are the same query)
explain (analyze, buffers) select * from device_events where key_box_id = :'box' order by occurred_at desc, id desc limit 50;
