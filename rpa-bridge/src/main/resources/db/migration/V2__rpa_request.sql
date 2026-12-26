create table rpa_request (
    request_id     varchar(128) primary key,
    correlation_id varchar(256),
    reply_to       varchar(256) not null,
    status         varchar(16)  not null,
    queue_item_id  bigint,
    received_at    timestamptz  not null default now(),
    deadline_at    timestamptz  not null,
    updated_at     timestamptz  not null default now()
);
create index rpa_request_open on rpa_request (deadline_at) where status in ('RECEIVED', 'QUEUED');

create table reply_outbox (
    reply_id        varchar(160) primary key,
    correlation_id  varchar(256),
    destination     varchar(256) not null,
    body            text         not null,
    attempts        int          not null default 0,
    created_at      timestamptz  not null default now(),
    next_attempt_at timestamptz  not null default now(),
    sent_at         timestamptz,
    last_error      text
);
create index reply_outbox_pending on reply_outbox (next_attempt_at) where sent_at is null;
