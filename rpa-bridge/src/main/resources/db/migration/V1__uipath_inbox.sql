create table uipath_inbox (
    event_key       varchar(200) primary key,
    payload         jsonb        not null,
    attempts        int          not null default 0,
    next_attempt_at timestamptz  not null default now(),
    received_at     timestamptz  not null default now(),
    processed_at    timestamptz,
    last_error      text
);

create index uipath_inbox_pending on uipath_inbox (next_attempt_at) where processed_at is null;
create index uipath_inbox_processed on uipath_inbox (processed_at) where processed_at is not null;
