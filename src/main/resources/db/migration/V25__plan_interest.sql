-- Interest in paid plans before payments open. Counts actions only, one small row per person, day and action
-- (no text, no film ids), so the owner's statistics page needs no outside analytics tool.
create table usage_events (
    user_id    bigint      not null references users (id) on delete cascade,
    day        date        not null,                          -- UTC
    kind       varchar(10) not null check (kind in ('ACTIVE', 'LIMIT', 'PRICES', 'PRESS', 'UNLOCK')),
    detail     varchar(20) not null default '',               -- the limit, or PLAN:PERIOD for a press
    source     varchar(20) not null default '',               -- what led to the prices or the press
    partner_id bigint references users (id) on delete set null, -- ACTIVE only: the partner linked that day
    primary key (user_id, day, kind, detail, source)
);
create index ix_usage_events_day on usage_events (day);

-- One row per person and plan they asked for: whether to email them when it opens, and what they want in it.
create table plan_interest (
    user_id     bigint      not null references users (id) on delete cascade,
    plan        varchar(10) not null check (plan in ('SOLO', 'DUO', 'GROUP')),
    pressed_at  timestamp   not null,
    notify_at   timestamp,
    answer      varchar(500),
    answered_at timestamp,
    primary key (user_id, plan)
);

-- The free unlock of one chosen plan, once per account. Set once and never cleared, like the Duo trial.
alter table users add column plan_unlock varchar(10) check (plan_unlock in ('SOLO', 'DUO', 'GROUP'));
alter table users add column plan_unlock_ends_at timestamp;
