-- minimal copy of the tables used by the event history benchmark (CT15)
-- device_events is copied from V8 (table, idx_device_events_box_time), V11/V12 (detail checks) and
-- V14 (device_events_box_cursor_idx, device_events_alert_cursor_idx); key_boxes keeps only the id
-- if one of those migrations changes, update this file so the benchmark still matches the real schema

drop table if exists device_events;
drop table if exists key_boxes;

create table key_boxes (
    id uuid primary key default gen_random_uuid()
);

create table device_events (
    id          uuid primary key default gen_random_uuid(),
    key_box_id  uuid not null references key_boxes (id) on delete cascade,
    slot_number int,
    type        varchar(40) not null,
    occurred_at timestamptz not null,
    received_at timestamptz not null,
    detail      text,
    constraint device_events_detail_length check (detail is null or char_length(detail) <= 256),
    constraint device_events_detail_allowed
        check (detail is null or (type = 'MODE_CHANGED' and detail in ('ONLINE', 'DEGRADED')))
);

-- V8
create index idx_device_events_box_time on device_events (key_box_id, occurred_at desc);
-- V14
create index device_events_box_cursor_idx on device_events (key_box_id, occurred_at desc, id desc);
create index device_events_alert_cursor_idx on device_events (key_box_id, type, occurred_at desc, id desc);
