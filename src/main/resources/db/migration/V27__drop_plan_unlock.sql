-- The free unlock of one plan was tried on staging only and dropped by the owner: running ones end with this release.
delete from usage_events where kind = 'UNLOCK';
alter table usage_events drop constraint usage_events_kind_check;
alter table usage_events add constraint usage_events_kind_check check (kind in ('ACTIVE', 'LIMIT', 'PRICES', 'PRESS'));
alter table users drop column plan_unlock, drop column plan_unlock_ends_at;
