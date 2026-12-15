-- IMP-08 (D-11, D-14, D-17): invariants the database enforces, plus the weekly free AI chat counter.

-- Free AI chat allowance per ISO week; ai_chat_week_start is the Monday (UTC) the count belongs to.
alter table users add column ai_chat_messages_this_week integer not null default 0;
alter table users add column ai_chat_week_start date;

-- One partner only. Earlier races could leave one-sided or self links; clear them before the constraint.
-- After this every remaining link is mutual, so no two users can point at the same partner.
update users u set partner_id = null
where u.partner_id is not null
  and (u.partner_id = u.id
       or not exists (select 1 from users p where p.id = u.partner_id and p.partner_id = u.id));
alter table users add constraint uk_users_partner_id unique (partner_id);
alter table users add constraint ck_users_partner_not_self check (partner_id is null or partner_id <> id);

-- One watch group per user. Keep each user's oldest membership if earlier races created more than one.
delete from watch_group_members m
where exists (select 1 from watch_group_members o where o.user_id = m.user_id and o.id < m.id);
alter table watch_group_members add constraint uk_watch_group_members_user unique (user_id);
