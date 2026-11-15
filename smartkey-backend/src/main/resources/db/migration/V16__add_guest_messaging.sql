create table message_templates (
    id uuid primary key,
    owner_id uuid not null references users(id),
    message_type varchar(32) not null,
    subject_template varchar(255) not null,
    body_template text not null,
    enabled boolean not null default true,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    unique (owner_id, message_type)
);

create table reservation_guest_links (
    reservation_id uuid primary key references reservations(id),
    token_hash char(64) not null unique,
    encryption_key_id varchar(80),
    nonce bytea,
    token_ciphertext bytea,
    expires_at timestamptz not null,
    revoked_at timestamptz,
    created_at timestamptz not null,
    check ((token_ciphertext is null and nonce is null and encryption_key_id is null)
        or (token_ciphertext is not null and octet_length(nonce) = 12 and encryption_key_id is not null))
);

create table guest_messages (
    id uuid primary key,
    reservation_id uuid not null references reservations(id),
    owner_id uuid not null references users(id),
    message_type varchar(32) not null,
    recipient_email varchar(254) not null,
    revision integer not null default 0 check (revision >= 0),
    status varchar(20) not null check (status in
        ('SCHEDULED', 'PENDING', 'PROCESSING', 'SENT', 'RETRYING', 'FAILED', 'CANCELLED')),
    scheduled_at timestamptz not null,
    next_attempt_at timestamptz not null,
    attempts integer not null default 0 check (attempts >= 0),
    processing_started_at timestamptz,
    sent_at timestamptz,
    last_error varchar(80),
    codes_prepared boolean not null default false,
    encryption_key_id varchar(80),
    nonce bytea,
    encrypted_payload bytea,
    payload_expires_at timestamptz,
    created_at timestamptz not null,
    unique (reservation_id, message_type, revision),
    check ((encrypted_payload is null and nonce is null and encryption_key_id is null)
        or (encrypted_payload is not null and octet_length(nonce) = 12 and encryption_key_id is not null))
);

create index guest_messages_due_idx on guest_messages (status, next_attempt_at, scheduled_at);
create index guest_messages_processing_idx on guest_messages (status, processing_started_at);
create index guest_messages_owner_cursor_idx on guest_messages (owner_id, created_at desc, id desc);
create index guest_messages_reservation_idx on guest_messages (reservation_id, message_type, revision desc);
