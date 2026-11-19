alter table properties add column updated_at timestamptz not null default now();

create table house_guide_sections (
    id uuid primary key default gen_random_uuid(),
    property_id uuid not null references properties(id) on delete cascade,
    cabin_id uuid references cabins(id) on delete cascade,
    title varchar(120) not null check (length(btrim(title)) > 0),
    body varchar(4000) not null check (length(btrim(body)) > 0),
    sort_order integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index house_guide_sections_scope on house_guide_sections(property_id, cabin_id, sort_order);

create table reservation_checkins (
    reservation_id uuid primary key references reservations(id) on delete cascade,
    estimated_arrival_time time not null,
    vehicle_plate varchar(16),
    rules_accepted_at timestamptz not null,
    completed_at timestamptz not null,
    updated_at timestamptz not null
);

create table property_faq_items (
    id uuid primary key default gen_random_uuid(),
    property_id uuid not null references properties(id) on delete cascade,
    question varchar(200) not null check (length(btrim(question)) > 0),
    answer varchar(2000) not null check (length(btrim(answer)) > 0),
    sort_order integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index property_faq_items_property on property_faq_items(property_id, sort_order);
