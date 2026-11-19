--an imported calendar event and a reservation are the same booking only after the owner confirms the link
alter table ical_import_events
    add column linked_reservation_id uuid references reservations(id) on delete set null,
    add column linked_start_at timestamptz,
    add column linked_end_at timestamptz,
    add column linked_at timestamptz,
    add column removed_at timestamptz;

create unique index ical_import_events_one_link_per_reservation
    on ical_import_events(linked_reservation_id) where linked_reservation_id is not null;
