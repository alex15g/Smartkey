-- state of the mqtt account of every key box, the password itself lives only in the broker (as its own hash)
-- PENDING: the box is registered but the broker account does not exist yet or failed to be created
-- ACTIVE: the broker accepted the current password, version counts issued passwords
-- REVOKED: the broker account is disabled, a new issue enables it again with a new password
create table device_mqtt_credentials (
    key_box_id  uuid primary key references key_boxes (id) on delete cascade,
    device_id   varchar(64) not null unique,
    status      varchar(20) not null check (status in ('PENDING', 'ACTIVE', 'REVOKED')),
    version     integer not null default 0 check (version >= 0),
    issued_at   timestamptz,
    revoked_at  timestamptz,
    last_error  varchar(40),
    updated_at  timestamptz not null
);

insert into device_mqtt_credentials (key_box_id, device_id, status, updated_at)
select id, device_id, 'PENDING', now() from key_boxes;
