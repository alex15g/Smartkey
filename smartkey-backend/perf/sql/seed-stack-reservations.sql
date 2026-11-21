-- fills every cabin of the load test stack with a realistic reservation history
-- the demo seeder creates one finished stay ("Ana Demo"), it is the template that the rows are cloned from
-- per cabin: 360 finished stays over the last three years (one every 3 days) and 70 confirmed stays ahead
-- (one every 5 days, starting 40 days from now) so that the availability and search queries have real work to do

create temp table reservation_template as
select * from reservations where guest_name = 'Ana Demo' limit 1;

-- past stays: two nights each, finished, never overlapping
insert into reservations
select (jsonb_populate_record(null::reservations, to_jsonb(t) || jsonb_build_object(
           'id', gen_random_uuid(),
           'cabin_id', c.id,
           'check_in_at', ((current_date - (g * 3 + 3)) + time '15:00') at time zone 'Europe/Bucharest',
           'check_out_at', ((current_date - (g * 3 + 1)) + time '11:00') at time zone 'Europe/Bucharest',
           'status', 'CHECKED_OUT'))).*
from reservation_template t
cross join cabins c
cross join generate_series(0, 359) g;

-- future stays: three nights each, confirmed, with gaps between them
insert into reservations
select (jsonb_populate_record(null::reservations, to_jsonb(t) || jsonb_build_object(
           'id', gen_random_uuid(),
           'cabin_id', c.id,
           'check_in_at', ((current_date + (40 + g * 5)) + time '15:00') at time zone 'Europe/Bucharest',
           'check_out_at', ((current_date + (43 + g * 5)) + time '11:00') at time zone 'Europe/Bucharest',
           'status', 'CONFIRMED'))).*
from reservation_template t
cross join cabins c
cross join generate_series(0, 69) g;

vacuum (analyze) reservations;
select count(*) as reservations_total, count(distinct cabin_id) as cabins from reservations;
