alter table properties
    add column slug varchar(140),
    add column description text not null default '',
    add column location varchar(300) not null default '',
    add column public_email varchar(254),
    add column public_phone varchar(40),
    add column public_visible boolean not null default false,
    add column check_in_time time not null default '15:00',
    add column check_out_time time not null default '11:00',
    add column timezone varchar(80) not null default 'UTC',
    add column currency varchar(3) not null default 'EUR',
    add column terms_version varchar(80) not null default 'v1',
    add column terms_text text not null default '',
    add column cancellation_policy_version varchar(80) not null default 'v1',
    add column cancellation_policy text not null default '',
    add column guest_cancellation_enabled boolean not null default false,
    add column cancellation_deadline_hours integer not null default 24
        check (cancellation_deadline_hours >= 0);

update properties
set slug = trim(both '-' from regexp_replace(lower(name), '[^a-z0-9]+', '-', 'g'))
            || '-' || left(id::text, 8);

alter table properties alter column slug set not null;
create unique index properties_slug_unique on properties (slug);

create table property_payment_methods (
    id uuid primary key,
    property_id uuid not null references properties(id) on delete cascade,
    method varchar(20) not null check (method in ('CASH', 'BANK_TRANSFER', 'REVOLUT')),
    enabled boolean not null default false,
    instructions text not null default '',
    unique (property_id, method)
);

alter table cabins add column house_rules text not null default '';
alter table cabins add column featured boolean not null default false;

create table cabin_facilities (
    cabin_id uuid not null references cabins(id) on delete cascade,
    position integer not null check (position >= 0),
    facility varchar(100) not null,
    primary key (cabin_id, position)
);

create table cabin_photos (
    id uuid primary key,
    cabin_id uuid not null references cabins(id) on delete cascade,
    storage_key varchar(80) not null unique,
    content_type varchar(40) not null check (content_type in ('image/jpeg', 'image/png')),
    file_size bigint not null check (file_size > 0 and file_size <= 5242880),
    sort_order integer not null check (sort_order >= 0),
    created_at timestamptz not null,
    unique (cabin_id, sort_order)
);

alter table reservations
    add column estimated_arrival_time time,
    add column guest_notes varchar(2000),
    add column terms_accepted_at timestamptz,
    add column accepted_terms_version varchar(80),
    add column accepted_terms_snapshot text,
    add column cancellation_accepted_at timestamptz,
    add column accepted_cancellation_version varchar(80),
    add column accepted_cancellation_snapshot text,
    add column accepted_guest_cancellation_enabled boolean,
    add column accepted_cancellation_deadline_hours integer,
    add column payment_method varchar(20)
        check (payment_method is null or payment_method in ('CASH', 'BANK_TRANSFER', 'REVOLUT')),
    add column payment_instructions_snapshot text,
    add column payment_status varchar(30) not null default 'NOT_RECORDED'
        check (payment_status in ('NOT_RECORDED', 'PENDING', 'PARTIAL', 'PAID'));

alter table reservations add constraint reservation_terms_acceptance_consistent check (
    (terms_accepted_at is null and accepted_terms_version is null and accepted_terms_snapshot is null)
    or (terms_accepted_at is not null and accepted_terms_version is not null and accepted_terms_snapshot is not null)
);

alter table reservations add constraint reservation_cancellation_acceptance_consistent check (
    (cancellation_accepted_at is null and accepted_cancellation_version is null
        and accepted_cancellation_snapshot is null and accepted_guest_cancellation_enabled is null
        and accepted_cancellation_deadline_hours is null)
    or (cancellation_accepted_at is not null and accepted_cancellation_version is not null
        and accepted_cancellation_snapshot is not null and accepted_guest_cancellation_enabled is not null
        and accepted_cancellation_deadline_hours >= 0)
);

