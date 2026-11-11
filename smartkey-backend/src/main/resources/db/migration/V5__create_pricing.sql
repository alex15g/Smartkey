--pricing settings per cabin, one row per cabin
create table cabin_pricing (
    cabin_id uuid primary key references cabins (id) on delete cascade,
    currency varchar(3) not null,
    base_night_price numeric(10, 2) not null check (base_night_price >= 0),
    weekend_night_price numeric(10, 2) check (weekend_night_price >= 0),
    cleaning_fee numeric(10, 2) not null default 0 check (cleaning_fee >= 0),
    extra_guest_fee numeric(10, 2) not null default 0 check (extra_guest_fee >= 0),
    included_guests int not null check (included_guests > 0),
    min_nights int not null default 1 check (min_nights > 0),
    long_stay_nights int check (long_stay_nights > 1),
    long_stay_discount_percent numeric(5, 2) not null default 0
        check (long_stay_discount_percent between 0 and 100),
    updated_at timestamptz not null default now()
);

--seasons override the base price, the end date is not included
create table seasons (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins (id) on delete cascade,
    name varchar(80) not null,
    start_date date not null,
    end_date date not null,
    night_price numeric(10, 2) not null check (night_price >= 0),
    weekend_night_price numeric(10, 2) check (weekend_night_price >= 0),
    min_nights int check (min_nights > 0),
    constraint seasons_valid_period check (end_date > start_date),
    constraint seasons_no_overlap exclude using gist (
        cabin_id with =, daterange(start_date, end_date, '[)') with &&)
);

create index idx_seasons_cabin_start on seasons (cabin_id, start_date);

--price snapshot, stays null when the cabin has no pricing yet
alter table reservations
    add column total_price numeric(10, 2),
    add column price_currency varchar(3);
