-- stage 7b follow-up: late delivery, previous mode, offline door matching and the reported list version

-- late: the box sent the event after a reconnect, old rows were sent live
-- previous_mode: the mode before a MODE_CHANGED, unknown for old rows
alter table device_events
    add column late boolean not null default false,
    add column previous_mode varchar(20),
    add column offline_check varchar(10),
    add column matched_event_id uuid references device_events (id) on delete set null,
    add constraint device_events_previous_mode_allowed
        check (previous_mode is null or (type = 'MODE_CHANGED' and previous_mode in ('ONLINE', 'DEGRADED'))),
    add constraint device_events_offline_check_allowed
        check (offline_check is null or (type = 'DOOR_OPENED' and offline_check in ('PENDING', 'MATCHED', 'ALERTED')));

-- one offline code report justifies at most one door opening
create unique index uq_device_events_matched_event on device_events (matched_event_id)
    where matched_event_id is not null;

create index idx_device_events_offline_pending on device_events (key_box_id, occurred_at)
    where offline_check = 'PENDING';

-- the server marks an unauthorized opening that happened while the box was offline with a fixed word
alter table device_events drop constraint device_events_detail_allowed;
alter table device_events
    add constraint device_events_detail_allowed
        check (detail is null
            or (type = 'MODE_CHANGED' and detail in ('ONLINE', 'DEGRADED'))
            or (type = 'UNAUTHORIZED_DOOR_OPEN' and detail = 'OFFLINE'));

-- time of the newest mode information, so an older heartbeat can not undo a newer mode change
alter table key_boxes add column mode_changed_at timestamptz;

-- list version the box used when it accepted the code offline
alter table offline_codes add column used_sync_version bigint;
