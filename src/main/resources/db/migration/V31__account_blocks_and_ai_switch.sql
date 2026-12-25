-- The owner's "Users and safety" tab: pausing or banning an account, and switching the AI chat off.
-- block_type null = active. blocked_until null on a blocked account = until the owner undoes it.
alter table users add column block_type varchar(10) check (block_type in ('PAUSED', 'BANNED'));
alter table users add column blocked_until timestamp(6);

-- One row for the whole app; a missing row would mean "on".
create table app_switches (
    id           smallint primary key default 1 check (id = 1),
    ai_chat_on   boolean not null default true
);
insert into app_switches (id) values (1);
