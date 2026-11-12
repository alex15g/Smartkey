-- key boxes, slots, command outbox, events and message deduplication

create table key_boxes (
    id               uuid primary key default gen_random_uuid(),
    owner_id         uuid not null references users (id),
    device_id        varchar(64) not null unique,
    name             varchar(120) not null,
    online           boolean not null default false,
    last_seen_at     timestamptz,
    mode             varchar(20) not null default 'ONLINE' check (mode in ('ONLINE', 'DEGRADED')),
    firmware_version varchar(40),
    created_at       timestamptz not null default now()
);

create index idx_key_boxes_owner on key_boxes (owner_id);

-- one slot holds the key of one cabin, a cabin has one slot
create table slots (
    id          uuid primary key default gen_random_uuid(),
    key_box_id  uuid not null references key_boxes (id) on delete cascade,
    slot_number int not null check (slot_number > 0),
    cabin_id    uuid not null unique references cabins (id),
    key_state   varchar(20) not null default 'UNKNOWN' check (key_state in ('UNKNOWN', 'IN_BOX', 'WITH_GUEST')),
    door_state  varchar(20) not null default 'UNKNOWN' check (door_state in ('UNKNOWN', 'CLOSED', 'OPEN')),
    unique (key_box_id, slot_number)
);

-- the table is the transactional outbox: a command is saved in the same transaction as the business change
create table device_commands (
    id          uuid primary key,
    key_box_id  uuid not null references key_boxes (id) on delete cascade,
    device_id   varchar(64) not null,
    slot_number int,
    type        varchar(20) not null check (type in ('UNLOCK', 'DENY', 'SYNC_CODES', 'CAPTURE')),
    payload     text not null,
    status      varchar(20) not null check (status in ('PENDING', 'SENT', 'ACKED', 'REJECTED', 'EXPIRED', 'FAILED')),
    attempts    int not null default 0,
    created_at  timestamptz not null,
    expires_at  timestamptz not null,
    sent_at     timestamptz,
    acked_at    timestamptz
);

create index idx_device_commands_status_created on device_commands (status, created_at);
create index idx_device_commands_box on device_commands (key_box_id, created_at desc);

create table device_events (
    id          uuid primary key default gen_random_uuid(),
    key_box_id  uuid not null references key_boxes (id) on delete cascade,
    slot_number int,
    type        varchar(40) not null,
    occurred_at timestamptz not null,
    received_at timestamptz not null,
    detail      text
);

create index idx_device_events_box_time on device_events (key_box_id, occurred_at desc);

-- every mqtt message id is stored once, a repeated delivery is ignored
create table processed_messages (
    message_id  uuid primary key,
    received_at timestamptz not null
);
