alter table device_commands add column last_publish_attempt_at timestamptz;

update device_commands
set last_publish_attempt_at = coalesce(sent_at, created_at)
where attempts > 0;

create index idx_device_commands_status_attempt on device_commands (status, last_publish_attempt_at);
