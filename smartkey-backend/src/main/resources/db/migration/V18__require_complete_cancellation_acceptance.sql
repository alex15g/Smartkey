alter table reservations drop constraint reservation_cancellation_acceptance_consistent;

alter table reservations add constraint reservation_cancellation_acceptance_consistent check (
    (cancellation_accepted_at is null and accepted_cancellation_version is null
        and accepted_cancellation_snapshot is null and accepted_guest_cancellation_enabled is null
        and accepted_cancellation_deadline_hours is null)
    or (cancellation_accepted_at is not null and accepted_cancellation_version is not null
        and accepted_cancellation_snapshot is not null and accepted_guest_cancellation_enabled is not null
        and accepted_cancellation_deadline_hours is not null and accepted_cancellation_deadline_hours >= 0)
) not valid;
