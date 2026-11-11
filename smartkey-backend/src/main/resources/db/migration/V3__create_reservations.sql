create table reservations (
    id           uuid primary key default gen_random_uuid(),
    cabin_id     uuid not null references cabins (id),
    guest_name   varchar(160) not null,
    guest_email  varchar(254) not null,
    guest_count  int not null check (guest_count > 0),
    check_in_at  timestamptz not null,
    check_out_at timestamptz not null,
    status       varchar(20) not null
        check (status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT', 'CANCELLED', 'OVERDUE')),
    source       varchar(20) not null
        check (source in ('MANUAL', 'DIRECT', 'AIRBNB_ICAL')),
    version      bigint not null default 0,
    created_at   timestamptz not null default now(),

    constraint reservations_valid_period check (check_out_at > check_in_at),

    -- two active stays on the same cabin can never overlap (back to back is fine)
    constraint reservations_no_overlap exclude using gist (
        cabin_id with =,
        tstzrange(check_in_at, check_out_at, '[)') with &&
    ) where (status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'OVERDUE'))
);

create index idx_reservations_cabin_check_in on reservations (cabin_id, check_in_at);
