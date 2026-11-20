create table cabin_extras (
    id uuid primary key default gen_random_uuid(),
    property_id uuid not null references properties(id) on delete cascade,
    cabin_id uuid references cabins(id) on delete cascade,
    name varchar(120) not null check (length(btrim(name)) > 0),
    description varchar(500),
    price numeric(10,2) not null check (price >= 0),
    pricing_mode varchar(20) not null check (pricing_mode in ('PER_STAY', 'PER_NIGHT')),
    active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index cabin_extras_scope on cabin_extras(property_id, cabin_id);

create table coupons (
    id uuid primary key default gen_random_uuid(),
    property_id uuid not null references properties(id) on delete cascade,
    cabin_id uuid references cabins(id) on delete cascade,
    code varchar(40) not null check (code = upper(btrim(code)) and length(code) > 0),
    discount_type varchar(10) not null check (discount_type in ('PERCENT', 'FIXED')),
    discount_value numeric(10,2) not null check (discount_value > 0),
    valid_from date,
    valid_to date,
    max_uses integer check (max_uses is null or max_uses >= 1),
    used_count integer not null default 0 check (used_count >= 0),
    active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    check (discount_type <> 'PERCENT' or discount_value <= 100),
    check (valid_to is null or valid_from is null or valid_to >= valid_from),
    check (max_uses is null or used_count <= max_uses),
    unique (property_id, code)
);

create table reservation_extras (
    id uuid primary key default gen_random_uuid(),
    reservation_id uuid not null references reservations(id) on delete cascade,
    extra_id uuid references cabin_extras(id) on delete set null,
    name varchar(120) not null,
    pricing_mode varchar(20) not null,
    unit_price numeric(10,2) not null,
    units integer not null check (units >= 1),
    line_total numeric(10,2) not null
);

create index reservation_extras_reservation on reservation_extras(reservation_id);

alter table reservations
    add column coupon_id uuid references coupons(id) on delete set null,
    add column coupon_code varchar(40),
    add column coupon_discount numeric(10,2);
