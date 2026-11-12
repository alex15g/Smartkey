alter table access_codes
    drop constraint access_codes_valid_windows;

update access_codes
set departure_from = arrival_from
where revoked_at is null
  and departure_consumed_at is null
  and departure_code_hmac is not null;

alter table access_codes
    add constraint access_codes_valid_windows check (
        arrival_until > arrival_from
        and departure_until > departure_from);
