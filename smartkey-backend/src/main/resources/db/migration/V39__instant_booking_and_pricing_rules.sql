alter table cabins add column instant_booking boolean not null default false;

alter table cabin_pricing
    add column last_minute_days integer
        check (last_minute_days is null or last_minute_days between 0 and 365),
    add column last_minute_discount_percent numeric(5,2) not null default 0
        check (last_minute_discount_percent between 0 and 100),
    add column gap_max_nights integer
        check (gap_max_nights is null or gap_max_nights between 1 and 30),
    add column gap_discount_percent numeric(5,2) not null default 0
        check (gap_discount_percent between 0 and 100);
