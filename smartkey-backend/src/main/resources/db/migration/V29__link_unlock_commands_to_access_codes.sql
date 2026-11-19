-- an unlock remembers which code phase it consumed, so a definitive failure can give the guest the code back
-- only the id and the phase are stored, never the pin
alter table device_commands
    add column access_code_id uuid references access_codes (id) on delete set null,
    add column access_phase varchar(20) check (access_phase in ('ARRIVAL', 'DEPARTURE'));
