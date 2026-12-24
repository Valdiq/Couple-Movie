-- F-08, the personal Wrapped: when a film on a person's own list was watched. Same trigger as the shared and group
-- lists (V18): set when a row becomes WATCHED, cleared when it stops being WATCHED. Films already watched get the day
-- they were saved, the best date there is. Films that came with an import do not: they were watched long before the
-- import, and one import would fill the whole year. They stay without a date, so they count in no year.
alter table user_favorites add column watched_at timestamp(6);

update user_favorites f set watched_at = f.created_at
 where f.watch_status = 'WATCHED'
   and not exists (select 1 from history_imports h
                    where h.user_id = f.user_id and h.status = 'APPLIED'
                      and f.created_at between h.applied_at - interval '5 minutes' and h.applied_at + interval '1 minute');

create trigger user_favorites_watched_at before insert or update on user_favorites
    for each row execute function set_watched_at();

create index user_favorites_watched_idx on user_favorites (user_id, watched_at) where watched_at is not null;
