create table owner_notifications (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references users(id) on delete cascade,
    category varchar(60) not null,
    title varchar(160) not null,
    body text not null,
    entity_type varchar(40) not null,
    entity_id uuid not null,
    source_id uuid not null,
    created_at timestamptz not null default now(),
    read_at timestamptz,
    email_recipient varchar(254) not null,
    email_status varchar(20) not null check (email_status in ('PENDING','PROCESSING','RETRYING','SENT','FAILED','SKIPPED')),
    email_attempts integer not null default 0 check (email_attempts >= 0),
    email_next_attempt_at timestamptz not null default now(),
    email_processing_at timestamptz,
    email_last_error varchar(80),
    unique (owner_id, category, source_id)
);

create index owner_notifications_owner_time on owner_notifications(owner_id, created_at desc, id desc);
create index owner_notifications_email_due on owner_notifications(email_next_attempt_at, id)
    where email_status in ('PENDING','RETRYING','PROCESSING');
