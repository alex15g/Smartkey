create table cabins (
    id          uuid primary key default gen_random_uuid(),
    name        varchar(120) not null,
    description text,
    capacity    int not null check (capacity > 0),
    active      boolean not null default true,
    created_at  timestamptz not null default now()
);
