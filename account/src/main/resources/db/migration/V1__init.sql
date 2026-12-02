
create table accounts (
    id          uuid           not null,
    user_id     uuid           not null,
    status      varchar(20)    not null,
    opened_at   timestamp(6)   not null,
    closed_at   timestamp(6),
    created_at  timestamp(6)   not null,
    updated_at  timestamp(6)   not null,
    primary key (id),
    constraint uk_accounts_user_id unique (user_id),
    constraint accounts_status_check check (status in ('ACTIVE', 'INACTIVE', 'CLOSED'))
);

create table products (
    id              uuid            not null,
    account_id      uuid            not null,
    type            varchar(20)     not null,
    alias           varchar(255)    not null,
    balance         numeric(19, 4)  not null,
    currency        varchar(3)      not null,
    status          varchar(20)     not null,
    account_number  varchar(20)     not null,
    card_number     varchar(16)     not null,
    opened_at       timestamp(6)    not null,
    closed_at       timestamp(6),
    created_at      timestamp(6)    not null,
    updated_at      timestamp(6)    not null,
    primary key (id),
    constraint uk_products_account_number unique (account_number),
    constraint uk_products_card_number unique (card_number),
    constraint products_type_check check (type in ('SAVINGS', 'CHECKING')),
    constraint products_status_check check (status in ('ACTIVE', 'INACTIVE', 'CLOSED')),
    constraint fk_products_account foreign key (account_id) references accounts (id)
);

create table account_movements (
    id                          uuid            not null,
    product_id                  uuid            not null,
    operation_id                uuid            not null,
    operation_type              varchar(50)     not null,
    direction                   varchar(10)     not null,
    amount                      numeric(19, 4)  not null,
    balance_after               numeric(19, 4)  not null,
    counterparty_account_number varchar(20),
    description                 varchar(255),
    created_at                  timestamp(6)    not null,
    primary key (id),
    constraint uk_account_movements_operation_product_direction
        unique (operation_id, product_id, direction),
    constraint account_movements_direction_check check (direction in ('DEBIT', 'CREDIT')),
    constraint fk_account_movements_product foreign key (product_id) references products (id)
);

create table account_status_history (
    id              uuid            not null,
    account_id      uuid            not null,
    previous_status varchar(30),
    new_status      varchar(30)     not null,
    reason          varchar(255),
    changed_by      uuid            not null,
    changed_at      timestamp(6)    not null,
    primary key (id),
    constraint account_status_history_previous_status_check
        check (previous_status in ('ACTIVE', 'INACTIVE', 'CLOSED')),
    constraint account_status_history_new_status_check
        check (new_status in ('ACTIVE', 'INACTIVE', 'CLOSED')),
    constraint fk_account_status_history_account foreign key (account_id) references accounts (id)
);

create index idx_products_account_id on products (account_id);
create index idx_account_movements_product_id on account_movements (product_id);
create index idx_account_status_history_account_id on account_status_history (account_id);
