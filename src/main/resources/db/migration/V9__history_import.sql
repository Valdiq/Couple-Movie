-- F-04: Letterboxd and IMDb import. A preview is kept here until the user confirms it, so the confirm request only
-- carries the picks for ambiguous films. Confirming twice returns the stored result instead of writing again.
create table history_imports (
    id uuid primary key,
    user_id bigint not null references users (id) on delete cascade,
    status varchar(16) not null check (status in ('PREVIEW', 'APPLIED')),
    payload text not null,
    result text,
    created_at timestamp(6) not null,
    applied_at timestamp(6)
);

create index history_imports_user_created_idx on history_imports (user_id, created_at);
