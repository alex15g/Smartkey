create table calendar_reservation_holds (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    created_by uuid not null references users(id),
    start_at timestamptz not null,
    end_at timestamptz not null,
    expires_at timestamptz not null,
    reason varchar(300) not null,
    created_at timestamptz not null default now(),
    constraint calendar_reservation_holds_valid_period check (end_at > start_at),
    constraint calendar_reservation_holds_expiry check (expires_at > created_at)
);

create index calendar_reservation_holds_cabin_period on calendar_reservation_holds(cabin_id, start_at, end_at, expires_at);
create index calendar_reservation_holds_expiry on calendar_reservation_holds(expires_at);
