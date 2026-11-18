create table ical_import_feeds (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    feed_url_fingerprint varchar(64) not null,
    encryption_nonce bytea not null,
    encrypted_feed_url bytea not null,
    enabled boolean not null default true,
    next_sync_at timestamptz not null default now(),
    lease_until timestamptz,
    last_synced_at timestamptz,
    last_error_category varchar(40),
    created_at timestamptz not null default now(),
    unique (cabin_id, feed_url_fingerprint)
);

create index ical_import_feeds_due on ical_import_feeds(next_sync_at, id)
    where enabled = true;

create table ical_import_events (
    id uuid primary key default gen_random_uuid(),
    feed_id uuid not null references ical_import_feeds(id) on delete cascade,
    external_uid varchar(500) not null,
    start_at timestamptz not null,
    end_at timestamptz not null,
    summary varchar(300) not null default 'Unavailable',
    conflicted boolean not null default false,
    updated_at timestamptz not null default now(),
    constraint ical_import_events_valid_period check (end_at > start_at),
    unique (feed_id, external_uid)
);

create index ical_import_events_cabin_period on ical_import_events(feed_id, start_at, end_at);

create table ical_export_tokens (
    cabin_id uuid primary key references cabins(id) on delete cascade,
    token_hash varchar(64) not null unique,
    created_at timestamptz not null default now(),
    revoked_at timestamptz
);
