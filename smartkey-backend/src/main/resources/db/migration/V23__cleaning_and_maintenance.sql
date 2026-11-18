create table cleaning_tasks (
    id uuid primary key default gen_random_uuid(),
    reservation_id uuid not null unique references reservations(id) on delete cascade,
    cabin_id uuid not null references cabins(id) on delete cascade,
    status varchar(20) not null default 'TO_CLEAN' check (status in ('TO_CLEAN', 'IN_PROGRESS', 'CLEAN')),
    scheduled_at timestamptz not null,
    owner_note varchar(1000),
    started_at timestamptz,
    completed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index cleaning_tasks_cabin_schedule on cleaning_tasks(cabin_id, scheduled_at desc);

create table cleaning_task_access_tokens (
    task_id uuid primary key references cleaning_tasks(id) on delete cascade,
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    revoked_at timestamptz
);

insert into cleaning_tasks(reservation_id, cabin_id, scheduled_at, status, completed_at)
select id, cabin_id, check_out_at, 'TO_CLEAN', null
from reservations where status = 'CHECKED_OUT'
on conflict (reservation_id) do nothing;

create table maintenance_tickets (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    created_by uuid not null references users(id),
    title varchar(160) not null,
    category varchar(80) not null,
    description varchar(2000),
    status varchar(20) not null default 'OPEN' check (status in ('OPEN', 'IN_PROGRESS', 'RESOLVED')),
    cost numeric(10, 2) check (cost is null or cost >= 0),
    currency varchar(3) not null,
    opened_at date not null,
    resolved_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index maintenance_tickets_cabin_status on maintenance_tickets(cabin_id, status, updated_at desc);

create table maintenance_ticket_events (
    id uuid primary key default gen_random_uuid(),
    ticket_id uuid not null references maintenance_tickets(id) on delete cascade,
    actor_id uuid not null references users(id),
    action varchar(40) not null,
    detail varchar(1000),
    created_at timestamptz not null default now()
);

create index maintenance_ticket_events_ticket on maintenance_ticket_events(ticket_id, created_at desc, id desc);
