create table owner_staff_invites (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references users(id) on delete cascade,
    email varchar(254) not null,
    cabin_id uuid not null references cabins(id) on delete cascade,
    permission varchar(30) not null check (permission in ('CLEANING', 'RESERVATIONS')),
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    accepted_at timestamptz,
    created_at timestamptz not null default now()
);

create index owner_staff_invites_owner_created on owner_staff_invites(owner_id, created_at desc);

create table owner_staff_grants (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references users(id) on delete cascade,
    staff_user_id uuid not null references users(id) on delete cascade,
    cabin_id uuid not null references cabins(id) on delete cascade,
    permission varchar(30) not null check (permission in ('CLEANING', 'RESERVATIONS')),
    created_at timestamptz not null default now(),
    unique (owner_id, staff_user_id, cabin_id, permission)
);

create index owner_staff_grants_staff on owner_staff_grants(staff_user_id, permission, cabin_id);
