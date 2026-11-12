update device_events
set detail = null
where detail is not null
  and not (type = 'MODE_CHANGED' and detail in ('ONLINE', 'DEGRADED'));

alter table device_events
    add constraint device_events_detail_allowed
        check (detail is null or (type = 'MODE_CHANGED' and detail in ('ONLINE', 'DEGRADED'))) not valid;

alter table device_events validate constraint device_events_detail_length;
alter table device_events validate constraint device_events_detail_allowed;
