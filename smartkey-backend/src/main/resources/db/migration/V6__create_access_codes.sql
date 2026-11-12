--only the hmac of a code is stored, never the code itself
create table access_codes (
    id uuid primary key default gen_random_uuid(),
    reservation_id uuid not null references reservations (id),
    cabin_id uuid not null references cabins (id),
    code_hmac varchar(64) not null,
    valid_from timestamptz not null,
    valid_until timestamptz not null,
    consumed_at timestamptz,
    revoked_at timestamptz,
    created_at timestamptz not null default now(),
    constraint access_codes_valid_period check (valid_until > valid_from)
);

--two active codes of the same cabin can never be equal
create unique index uq_access_codes_active on access_codes (cabin_id, code_hmac)
    where consumed_at is null and revoked_at is null;

create index idx_access_codes_reservation on access_codes (reservation_id);

--every scan is recorded, used for the temporary lockout
create table access_attempts (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins (id),
    outcome varchar(20) not null check (outcome in ('GRANTED', 'DENIED', 'LOCKED_OUT')),
    attempted_at timestamptz not null
);

create index idx_access_attempts_cabin_time on access_attempts (cabin_id, attempted_at);
