-- F-08: Couple Wrapped (year in review).
-- The shared and group lists only had created_at, so the year a film was watched was unknown. watched_at is set by a
-- trigger whenever a row becomes WATCHED (every code path that changes watch_status, JPA or SQL, is covered) and is
-- cleared when it stops being WATCHED. A caller may set it explicitly (tests, imports). Rows watched before this
-- migration get their created_at, the best date there is.

alter table couple_movies add column watched_at timestamp(6);
alter table watch_group_movies add column watched_at timestamp(6);

update couple_movies set watched_at = created_at where watch_status = 'WATCHED';
update watch_group_movies set watched_at = created_at where watch_status = 'WATCHED';

create or replace function set_watched_at() returns trigger as $$
begin
    if new.watch_status is distinct from 'WATCHED' then
        new.watched_at := null;
    elsif tg_op = 'INSERT' then
        new.watched_at := coalesce(new.watched_at, now() at time zone 'utc');
    elsif old.watch_status is distinct from 'WATCHED' and new.watched_at is not distinct from old.watched_at then
        new.watched_at := now() at time zone 'utc';
    end if;
    return new;
end;
$$ language plpgsql;

create trigger couple_movies_watched_at before insert or update on couple_movies
    for each row execute function set_watched_at();
create trigger watch_group_movies_watched_at before insert or update on watch_group_movies
    for each row execute function set_watched_at();

create index couple_movies_watched_idx on couple_movies (couple_key, watched_at) where watched_at is not null;
create index watch_group_movies_watched_idx on watch_group_movies (group_id, watched_at) where watched_at is not null;

-- "Your Wrapped is ready" goes out once per couple or group and year, even with several instances: the scheduler
-- claims a row here (insert, conflict = someone else sent it) before it notifies anyone.
create table wrapped_notices (
    year integer not null,
    subject_key varchar(64) not null,
    notified_at timestamp(6) not null,
    primary key (year, subject_key)
);

alter table push_preferences add column wrapped boolean not null default true;
