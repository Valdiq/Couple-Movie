-- F-09: recommendations that learn from skips. One row per skip signal of one user: a left swipe in a live swipe
-- session, "another one" in Surprise Me, "Not for me" on a recommendation card, or a low rating (2 of 5 or less)
-- brought in by a Letterboxd or IMDb import. Skip history is personal: only its owner's rankings read it, it is never
-- shown to a partner or group, and deleting the account deletes it (ON DELETE CASCADE). Read with a time decay, so old
-- skips fade; "Reset what you've taught us" deletes a user's rows. New table and a defaulted column only: compatible
-- with the previous release.
create table skip_events (
    id bigserial primary key,
    user_id bigint not null references users (id) on delete cascade,
    imdb_id varchar(20) not null,
    source varchar(12) not null check (source in ('LIVE_SWIPE', 'SURPRISE', 'NOT_FOR_ME', 'IMPORT')),
    created_at timestamp(6) not null default now()
);

create index skip_events_user_idx on skip_events (user_id, created_at desc);
create index skip_events_user_film_idx on skip_events (user_id, imdb_id);

-- Days a skipped film stays out of recommendations, the live swipe deck and Surprise Me (0 = only ranked lower).
alter table users add column skip_hide_days smallint not null default 30 check (skip_hide_days between 0 and 365);

-- Left swipes made before this release count as skips from the moment they were made (guests have no user yet).
insert into skip_events (user_id, imdb_id, source, created_at)
select p.user_id, s.imdb_id, 'LIVE_SWIPE', s.swiped_at
  from live_swipe_swipes s join live_swipe_participants p on p.id = s.participant_id
 where not s.liked and p.user_id is not null and length(s.imdb_id) <= 20;
