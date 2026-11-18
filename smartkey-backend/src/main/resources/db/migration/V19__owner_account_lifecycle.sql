alter table users add column email_verified boolean;

update users set email_verified = true;

alter table users alter column email_verified set default false;
alter table users alter column email_verified set not null;

create table account_action_tokens (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references users(id) on delete cascade,
    purpose varchar(30) not null check (purpose in ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    token_hash varchar(64) not null unique,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    consumed_at timestamptz,
    revoked_at timestamptz,
    constraint account_action_token_expiry check (expires_at > created_at)
);

create index account_action_tokens_user_purpose on account_action_tokens(user_id, purpose, created_at desc);
create index account_action_tokens_expiry on account_action_tokens(expires_at);
