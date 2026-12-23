-- AI use per UTC day and model, for the cost estimate on the admin System page. ai_daily_spend stays the spend cap.
create table ai_usage (
    day date not null,
    model varchar(100) not null,
    calls bigint not null default 0,
    input_tokens bigint not null default 0,
    output_tokens bigint not null default 0,
    primary key (day, model)
);
