-- inbound device messages that could not be processed and were acknowledged to the broker
-- payload is a sanitized copy: only the fields the handler reads, never the code of a scan
create table device_dead_letters (
    id             uuid primary key default gen_random_uuid(),
    dedup_key      varchar(80) unique,
    message_id     uuid,
    topic          varchar(255) not null,
    device_id      varchar(64),
    channel        varchar(20),
    payload        text,
    reason         varchar(30) not null check (reason in ('INVALID_PAYLOAD', 'PROCESSING_FAILED')),
    error_type     varchar(300),
    first_failed_at timestamptz not null,
    last_failed_at  timestamptz not null,
    attempts       integer not null default 1 check (attempts >= 1)
);

create index device_dead_letters_last_failed on device_dead_letters(last_failed_at desc);
