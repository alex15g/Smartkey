-- which indexes the benchmark actually used, and what they cost on disk
\echo ##### INDEX USAGE #####
select indexrelname as index_name, idx_scan, idx_tup_read, pg_size_pretty(pg_relation_size(indexrelid)) as size
  from pg_stat_user_indexes where relname = 'device_events' order by indexrelname;
select pg_size_pretty(pg_table_size('device_events')) as table_size, count(*) as total_rows from device_events;
show server_version;
show shared_buffers;
show work_mem;
