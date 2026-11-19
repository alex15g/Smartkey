alter table reservations add column deposit_amount numeric(10, 2) check (deposit_amount >= 0);
alter table reservations add column deposit_due_at timestamptz;
alter table reservations add column balance_due_at timestamptz;

alter table reservations drop constraint reservations_payment_status_check;
alter table reservations add constraint reservations_payment_status_check
    check (payment_status in ('NOT_RECORDED', 'PENDING', 'PARTIAL', 'DEPOSIT_PAID', 'PAID'));
