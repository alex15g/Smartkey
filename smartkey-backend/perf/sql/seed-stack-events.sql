-- seeds 1,000,000 device_events rows for one registered key box in the load test stack
-- run with: psql -v key_box_id=<uuid> -f seed-stack-events.sql
-- same distribution as 02-seed.sql: about 5 percent alert types, 24 months of history

select setseed(0.42);

insert into device_events (id, key_box_id, slot_number, type, occurred_at, received_at)
select gen_random_uuid(),
       :'key_box_id'::uuid,
       1 + floor(random() * 4)::int,
       case when r.type_roll < 0.30 then 'DOOR_OPENED'
            when r.type_roll < 0.60 then 'DOOR_CLOSED'
            when r.type_roll < 0.75 then 'KEY_REMOVED'
            when r.type_roll < 0.90 then 'KEY_RETURNED'
            when r.type_roll < 0.95 then 'SCAN_REJECTED'
            when r.type_roll < 0.97 then 'UNAUTHORIZED_DOOR_OPEN'
            when r.type_roll < 0.985 then 'KEY_STATE_CONFLICT'
            else 'BACKUP_CODE_USED' end,
       r.at,
       r.at + interval '1 second'
from (
    select random() as type_roll,
           now() - (random() * interval '730 days') as at
    from generate_series(1, 1000000)
) r;

vacuum (analyze) device_events;
