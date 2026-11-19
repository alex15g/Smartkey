alter table cabins add column checklist_required boolean not null default false;

create table cabin_checklist_items (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    position integer not null check (position >= 0),
    label varchar(160) not null,
    unique (cabin_id, position)
);

create table cleaning_task_items (
    id uuid primary key default gen_random_uuid(),
    task_id uuid not null references cleaning_tasks(id) on delete cascade,
    position integer not null check (position >= 0),
    label varchar(160) not null,
    done_at timestamptz,
    done_by uuid references users(id) on delete set null,
    unique (task_id, position)
);

create table cleaning_task_photos (
    id uuid primary key default gen_random_uuid(),
    task_id uuid not null references cleaning_tasks(id) on delete cascade,
    storage_key varchar(80) not null unique,
    content_type varchar(40) not null,
    file_size bigint not null check (file_size > 0),
    uploaded_by uuid not null references users(id) on delete cascade,
    created_at timestamptz not null default now()
);

create index cleaning_task_photos_task on cleaning_task_photos(task_id, created_at, id);

create table trade_contacts (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references users(id) on delete cascade,
    name varchar(120) not null,
    trade varchar(80) not null,
    phone varchar(40),
    email varchar(254),
    notes varchar(1000),
    active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index trade_contacts_owner on trade_contacts(owner_id, active, name);

alter table maintenance_tickets add column contact_id uuid references trade_contacts(id) on delete set null;

create table incidents (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    cleaning_task_id uuid references cleaning_tasks(id) on delete set null,
    reported_by uuid not null references users(id) on delete cascade,
    reporter_role varchar(10) not null check (reporter_role in ('OWNER', 'STAFF')),
    title varchar(160) not null,
    description varchar(2000),
    status varchar(20) not null default 'OPEN' check (status in ('OPEN', 'IN_PROGRESS', 'RESOLVED')),
    contact_id uuid references trade_contacts(id) on delete set null,
    resolved_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index incidents_cabin_status on incidents(cabin_id, status, updated_at desc);
create index incidents_reporter on incidents(reported_by, created_at desc);

create table incident_events (
    id uuid primary key default gen_random_uuid(),
    incident_id uuid not null references incidents(id) on delete cascade,
    actor_id uuid not null references users(id) on delete cascade,
    action varchar(40) not null,
    detail varchar(1000),
    created_at timestamptz not null default now()
);

create index incident_events_incident on incident_events(incident_id, created_at desc, id desc);
