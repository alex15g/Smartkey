--one code, two single use phases: arrival and departure, each with its own window
alter table access_codes rename column valid_from to arrival_from;
alter table access_codes rename column valid_until to arrival_until;
alter table access_codes rename column consumed_at to arrival_consumed_at;

alter table access_codes
    add column departure_from timestamptz,
    add column departure_until timestamptz,
    add column departure_consumed_at timestamptz;

--codes created before this migration get a departure window of two hours after the old end
update access_codes
set departure_from = arrival_until,
    departure_until = arrival_until + interval '2 hours';

alter table access_codes
    alter column departure_from set not null,
    alter column departure_until set not null;

alter table access_codes drop constraint access_codes_valid_period;
alter table access_codes add constraint access_codes_valid_windows check (
    arrival_until > arrival_from
    and departure_until > departure_from
    and departure_from >= arrival_until);

--a code stays reserved until its departure is used or the code is revoked
drop index uq_access_codes_active;
create unique index uq_access_codes_active on access_codes (cabin_id, code_hmac)
    where departure_consumed_at is null and revoked_at is null;

alter table access_attempts
    add column phase varchar(10) check (phase in ('ARRIVAL', 'DEPARTURE'));
