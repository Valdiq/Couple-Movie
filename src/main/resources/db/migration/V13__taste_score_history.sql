-- F-06: compatibility score history, one row per couple (or group) per day, so the app can show how the score
-- changes over time. The score itself is computed on read from ratings, favourites and watched films and cached in
-- memory; only this small history is stored. The user and group columns exist so deleting an account or a group
-- removes its history (ON DELETE CASCADE). New table only: compatible with the previous release.
create table taste_score_history (
    subject_key varchar(64) not null,
    day date not null,
    score smallint not null check (score between 0 and 100),
    user_low bigint references users (id) on delete cascade,
    user_high bigint references users (id) on delete cascade,
    group_id bigint references watch_groups (id) on delete cascade,
    primary key (subject_key, day),
    check ((group_id is null) = (user_low is not null and user_high is not null))
);
