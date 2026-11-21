-- seeds 1,000,000 device_events rows over 5 key boxes (CT15)
-- box 1 gets 60 percent of the rows (the heavy box that the benchmark pages through)
-- the same seed is deterministic: setseed makes random() repeatable
-- about 5 percent of the rows are alert types, the rest is normal door and key traffic

select setseed(0.42);

insert into key_boxes (id)
select ('00000000-0000-0000-0000-00000000000' || n)::uuid from generate_series(1, 5) n;

insert into device_events (id, key_box_id, slot_number, type, occurred_at, received_at)
select gen_random_uuid(),
       ('00000000-0000-0000-0000-00000000000' ||
           case when r.box_roll < 0.60 then 1
                when r.box_roll < 0.75 then 2
                when r.box_roll < 0.87 then 3
                when r.box_roll < 0.95 then 4
                else 5 end)::uuid,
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
    select random() as box_roll,
           random() as type_roll,
           -- 24 months back from a fixed date, so results do not depend on when the seed runs
           timestamptz '2026-11-01 00:00:00+00' - (random() * interval '730 days') as at
    from generate_series(1, 1000000)
) r;

-- a fresh table must be analysed, otherwise the planner works with empty statistics
vacuum (analyze) device_events;
vacuum (analyze) key_boxes;
