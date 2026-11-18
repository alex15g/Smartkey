create table owner_expenses (
    id uuid primary key default gen_random_uuid(),
    cabin_id uuid not null references cabins(id) on delete cascade,
    created_by uuid not null references users(id),
    category varchar(80) not null,
    description varchar(500),
    amount numeric(10, 2) not null check (amount > 0),
    currency varchar(3) not null,
    spent_at date not null,
    created_at timestamptz not null default now()
);

create index owner_expenses_cabin_spent_at on owner_expenses(cabin_id, spent_at desc);
