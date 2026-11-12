alter table access_codes alter column arrival_code_hmac drop not null;

alter table device_events
    add constraint device_events_detail_length check (detail is null or char_length(detail) <= 256) not valid;
