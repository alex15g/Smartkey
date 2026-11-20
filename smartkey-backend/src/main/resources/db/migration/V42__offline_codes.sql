-- offline backup codes for the degraded mode (H-3a)
-- only verification data is stored: a pbkdf2 verifier for the box and an hmac for uniqueness, never the pin

create table offline_codes (
    id                uuid primary key default gen_random_uuid(),
    key_box_id        uuid not null references key_boxes (id) on delete cascade,
    slot_number       int not null check (slot_number > 0),
    cabin_id          uuid not null references cabins (id),
    kind              varchar(20) not null check (kind in ('BACKUP', 'ARRIVAL', 'DEPARTURE')),
    label             varchar(60),
    code_hmac         varchar(64) not null,
    pbkdf2_salt       varchar(64) not null,
    pbkdf2_hash       varchar(64) not null,
    pbkdf2_iterations int not null check (pbkdf2_iterations > 0),
    valid_from        timestamptz not null,
    valid_until       timestamptz not null,
    added_in_version  bigint not null,
    used_at           timestamptz,
    needs_review      boolean not null default false,
    reviewed_at       timestamptz,
    revoked_at        timestamptz,
    access_code_id    uuid references access_codes (id) on delete set null,
    reservation_id    uuid references reservations (id),
    created_at        timestamptz not null,
    constraint offline_codes_valid_period check (valid_until > valid_from)
);

-- two live codes of the same slot can never be equal, the box could not tell them apart
create unique index uq_offline_codes_live on offline_codes (key_box_id, slot_number, code_hmac)
    where used_at is null and revoked_at is null;

create index idx_offline_codes_box_slot on offline_codes (key_box_id, slot_number);

-- the version grows with every change of the code set, the synced version is the last one the box confirmed
alter table key_boxes
    add column codes_version bigint not null default 0,
    add column synced_codes_version bigint not null default 0,
    add column codes_synced_at timestamptz;

alter table device_commands add column sync_version bigint;

alter table access_attempts
    add column source varchar(10) not null default 'ONLINE' check (source in ('ONLINE', 'OFFLINE')),
    add column offline_code_id uuid references offline_codes (id) on delete set null;
