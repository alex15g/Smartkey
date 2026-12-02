-- stage 9 step 2: what opened a compartment last and what happened after it
-- a stay is checked in only when the same opening shows the key removed and the door closed afterwards
-- opening_kind: the cause of the last opening, empty once the opening is over
alter table slots
    add column opening_kind varchar(20)
        check (opening_kind in ('ARRIVAL_PIN', 'DEPARTURE_PIN', 'OWNER', 'STAFF_CARD', 'OFFLINE_CODE')),
    add column opening_key_removed_at timestamptz,
    add column opening_door_closed_at timestamptz;
