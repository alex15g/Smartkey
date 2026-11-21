-- rfid cards of the staff (CF28): only an hmac of the uid is stored, never the uid
-- a card with revoked_at set is no longer accepted, its uid can be registered again

create table staff_rfid_cards (
    id           uuid primary key default gen_random_uuid(),
    owner_id     uuid not null references users (id) on delete cascade,
    label        varchar(60) not null,
    uid_hmac     varchar(64) not null,
    created_at   timestamptz not null,
    revoked_at   timestamptz,
    last_used_at timestamptz
);

-- the same live uid can not belong to two cards, the box could not tell whose card it is
create unique index uq_staff_rfid_cards_live_uid on staff_rfid_cards (uid_hmac) where revoked_at is null;

create index idx_staff_rfid_cards_owner on staff_rfid_cards (owner_id, created_at desc);

-- the cabins whose compartment a card can open
create table staff_rfid_card_cabins (
    card_id  uuid not null references staff_rfid_cards (id) on delete cascade,
    cabin_id uuid not null references cabins (id) on delete cascade,
    primary key (card_id, cabin_id)
);

create index idx_staff_rfid_card_cabins_cabin on staff_rfid_card_cabins (cabin_id);

-- an accepted tap is written like any other access attempt, with its own source
alter table access_attempts drop constraint access_attempts_source_check;
alter table access_attempts
    add constraint access_attempts_source_check check (source in ('ONLINE', 'OFFLINE', 'RFID')),
    add column staff_card_id uuid references staff_rfid_cards (id) on delete set null;
