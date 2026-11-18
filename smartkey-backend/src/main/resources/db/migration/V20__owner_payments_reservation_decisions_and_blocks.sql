alter table reservations drop constraint reservations_status_check;
alter table reservations add constraint reservations_status_check
    check (status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT', 'CANCELLED', 'REJECTED', 'OVERDUE'));

alter table reservations drop constraint reservations_no_overlap;
alter table reservations add constraint reservations_no_overlap exclude using gist (
    cabin_id with =,
    tstzrange(check_in_at, check_out_at, '[)') with &&
) where (status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'OVERDUE'));

alter table reservations add column decision_reason varchar(500);
alter table reservations add column owner_note varchar(2000);

create table reservation_payments (
    id uuid primary key default gen_random_uuid(),
    reservation_id uuid not null references reservations(id) on delete cascade,
    received_by uuid not null references users(id),
    amount numeric(10, 2) not null check (amount > 0),
    method varchar(20) not null check (method in ('CASH', 'BANK_TRANSFER', 'REVOLUT')),
    received_at timestamptz not null,
    note varchar(500),
    created_at timestamptz not null default now()
);

create index reservation_payments_reservation_received on reservation_payments(reservation_id, received_at desc);
create index reservation_payments_received_by on reservation_payments(received_by, received_at desc);

create table calendar_blocks (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    start_at timestamptz not null,
    end_at timestamptz not null,
    reason varchar(300) not null,
    created_by uuid not null references users(id),
    created_at timestamptz not null default now(),
    constraint calendar_blocks_valid_period check (end_at > start_at)
);

create index calendar_blocks_cabin_period on calendar_blocks(cabin_id, start_at, end_at);
