create table security_deposits (
    id uuid primary key default gen_random_uuid(),
    reservation_id uuid not null unique references reservations(id) on delete cascade,
    incident_id uuid references incidents(id) on delete set null,
    amount numeric(10, 2) not null check (amount > 0),
    currency varchar(3) not null,
    status varchar(20) not null default 'PENDING'
        check (status in ('PENDING', 'COLLECTED', 'RETURNED', 'PARTIALLY_WITHHELD', 'WITHHELD')),
    withheld_amount numeric(10, 2) not null default 0 check (withheld_amount >= 0),
    owner_note varchar(1000),
    collected_at timestamptz,
    settled_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    check (
        (status = 'WITHHELD' and withheld_amount = amount)
        or (status = 'PARTIALLY_WITHHELD' and withheld_amount > 0 and withheld_amount < amount)
        or (status in ('PENDING', 'COLLECTED', 'RETURNED') and withheld_amount = 0)
    )
);

create index security_deposits_status on security_deposits(status, updated_at desc);

create table recurring_tasks (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references users(id) on delete cascade,
    cabin_id uuid not null references cabins(id) on delete cascade,
    title varchar(160) not null,
    category varchar(80) not null,
    description varchar(2000),
    contact_id uuid references trade_contacts(id) on delete set null,
    currency varchar(3) not null,
    interval_days integer not null check (interval_days between 1 and 366),
    next_due_date date not null,
    active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index recurring_tasks_due on recurring_tasks(active, next_due_date);
create index recurring_tasks_owner on recurring_tasks(owner_id, active, next_due_date);

alter table maintenance_tickets add column recurring_task_id uuid references recurring_tasks(id) on delete set null;
alter table maintenance_tickets add column due_date date;

create unique index maintenance_tickets_recurring_due
    on maintenance_tickets(recurring_task_id, due_date) where recurring_task_id is not null;
