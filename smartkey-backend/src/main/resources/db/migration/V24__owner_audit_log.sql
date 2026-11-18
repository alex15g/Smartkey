create table owner_audit_log (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references users(id) on delete cascade,
    action varchar(60) not null,
    entity_type varchar(40) not null,
    entity_id uuid not null,
    detail varchar(1000),
    created_at timestamptz not null default now()
);

create index owner_audit_log_owner_time on owner_audit_log(owner_id, created_at desc, id desc);
