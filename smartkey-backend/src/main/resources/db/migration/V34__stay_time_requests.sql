create table stay_time_requests (
    id uuid primary key,
    reservation_id uuid not null references reservations(id) on delete cascade,
    kind varchar(20) not null check (kind in ('EARLY_CHECK_IN', 'LATE_CHECK_OUT')),
    requested_at timestamptz not null,
    original_at timestamptz not null,
    guest_note varchar(500),
    status varchar(20) not null default 'PENDING' check (status in ('PENDING', 'APPROVED', 'REJECTED')),
    decision_reason varchar(500),
    created_at timestamptz not null,
    decided_at timestamptz
);

create unique index stay_time_requests_one_pending
    on stay_time_requests (reservation_id, kind) where status = 'PENDING';
create index stay_time_requests_reservation_idx on stay_time_requests (reservation_id, created_at desc);
