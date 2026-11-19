alter table reservations
    add column privacy_accepted_at timestamptz,
    add column privacy_notice_version varchar(80),
    add column anonymized_at timestamptz;

alter table reservations add constraint reservation_privacy_acceptance_consistent check (
    (privacy_accepted_at is null and privacy_notice_version is null)
    or (privacy_accepted_at is not null and privacy_notice_version is not null)
);

create index reservations_retention_idx on reservations (check_out_at)
    where anonymized_at is null and status in ('CHECKED_OUT', 'CANCELLED', 'REJECTED');
