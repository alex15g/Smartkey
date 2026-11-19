create table reservation_refunds (
    id uuid primary key default gen_random_uuid(),
    reservation_id uuid not null references reservations(id) on delete cascade,
    recorded_by uuid not null references users(id),
    amount numeric(10, 2) not null check (amount > 0),
    method varchar(20) not null check (method in ('CASH', 'BANK_TRANSFER', 'REVOLUT')),
    refunded_at timestamptz not null,
    note varchar(500),
    created_at timestamptz not null default now()
);

create index reservation_refunds_reservation_refunded on reservation_refunds(reservation_id, refunded_at desc);

alter table reservations
    add column cancellation_penalty_amount numeric(10, 2) check (cancellation_penalty_amount >= 0),
    add column cancellation_penalty_note varchar(500);
