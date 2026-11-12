create table rate_limit_windows (
    scope varchar(80) not null,
    subject_hash char(64) not null,
    window_started_at timestamptz not null,
    request_count integer not null check (request_count > 0),
    expires_at timestamptz not null,
    primary key (scope, subject_hash),
    check (expires_at > window_started_at)
);

create index rate_limit_windows_expires_at_idx on rate_limit_windows (expires_at);

create table api_idempotency (
    operation varchar(80) not null,
    scope_hash char(64) not null,
    idempotency_key_hash char(64) not null,
    request_hash char(64) not null,
    resource_id uuid,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    primary key (operation, scope_hash, idempotency_key_hash),
    check (expires_at > created_at)
);

create index api_idempotency_expires_at_idx on api_idempotency (expires_at);

create index device_events_box_cursor_idx on device_events (key_box_id, occurred_at desc, id desc);
create index device_events_alert_cursor_idx on device_events (key_box_id, type, occurred_at desc, id desc);
