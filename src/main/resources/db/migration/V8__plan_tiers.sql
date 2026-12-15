-- IMP-14 (final plan P4.1): Free, Solo, Duo and Group plans replace the single Pro flag.
-- subscription_plan is now the user's own plan for the Me space (FREE, SOLO or DUO). A Group plan belongs to the
-- group host (group_plan_slots) and upgrades the group the host owns. Duo coverage of a partner is not stored:
-- it follows the partner link, so it ends the moment the couple unlinks.

-- Drop the old FREE/PRO check, whatever name PostgreSQL gave it.
do $$
declare c record;
begin
  for c in select con.conname from pg_constraint con
           join pg_class rel on rel.oid = con.conrelid
           where rel.relname = 'users' and con.contype = 'c'
             and pg_get_constraintdef(con.oid) like '%subscription_plan%'
  loop
    execute format('alter table users drop constraint %I', c.conname);
  end loop;
end $$;

-- Existing Pro users keep their upgrade as Solo (the payer's own Me space).
update users set subscription_plan = 'SOLO' where subscription_plan = 'PRO';
update users set subscription_plan = 'FREE' where subscription_plan is null;
alter table users alter column subscription_plan set default 'FREE';
alter table users alter column subscription_plan set not null;
alter table users add constraint ck_users_subscription_plan check (subscription_plan in ('FREE','SOLO','DUO'));

-- 7-day in-app Duo trial, no card. Set once and never cleared, so it also records that the trial was used.
alter table users add column duo_trial_ends_at timestamp(6);

-- Group plan of a host: paid slots (6 included, up to 10). Null = no Group plan.
alter table users add column group_plan_slots integer;
alter table users add constraint ck_users_group_plan_slots check (group_plan_slots is null or group_plan_slots > 0);

-- Paid AI chat allowance per calendar month (UTC). A Duo couple shares the payer's counter.
alter table users add column ai_chat_messages_this_month integer not null default 0;
alter table users add column ai_chat_month_start date;
