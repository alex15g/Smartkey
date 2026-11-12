alter table access_codes rename column code_hmac to arrival_code_hmac;
alter table access_codes add column departure_code_hmac varchar(64);

update access_codes
set revoked_at = coalesce(revoked_at, now())
where revoked_at is null;

drop index uq_access_codes_active;

create unique index uq_access_codes_active_arrival on access_codes (cabin_id, arrival_code_hmac)
    where arrival_consumed_at is null and revoked_at is null;

create unique index uq_access_codes_active_departure on access_codes (cabin_id, departure_code_hmac)
    where departure_consumed_at is null and departure_code_hmac is not null and revoked_at is null;
