-- Owner accounts and properties are added without deleting existing cabin/reservation data.
create table users (
    id            uuid primary key default gen_random_uuid(),
    email         varchar(254) not null,
    password_hash varchar(100) not null,
    user_role     varchar(30) not null check (user_role in ('OWNER', 'STAFF', 'ADMIN')),
    enabled       boolean not null default true,
    created_at    timestamptz not null default now(),
    constraint users_email_unique unique (email)
);

create table properties (
    id         uuid primary key default gen_random_uuid(),
    owner_id   uuid not null references users (id),
    name       varchar(120) not null,
    created_at timestamptz not null default now()
);

create index idx_properties_owner_created on properties (owner_id, created_at);

-- Nullable only to preserve pre-Step-2 cabins. New API-created cabins always have a property.
-- Existing rows remain unassigned and are deliberately not exposed to any owner until migrated.
alter table cabins add column property_id uuid references properties (id);
create index idx_cabins_property_created on cabins (property_id, created_at);

create table refresh_tokens (
    id               uuid primary key default gen_random_uuid(),
    user_id          uuid not null references users (id) on delete cascade,
    token_hash       varchar(64) not null,
    family_id        uuid not null,
    expires_at       timestamptz not null,
    revoked_at       timestamptz,
    replaced_by_hash varchar(64),
    created_at       timestamptz not null default now(),
    constraint refresh_tokens_hash_unique unique (token_hash)
);

create index idx_refresh_tokens_family on refresh_tokens (family_id);
create index idx_refresh_tokens_user on refresh_tokens (user_id);
create index idx_refresh_tokens_expiry on refresh_tokens (expires_at);
