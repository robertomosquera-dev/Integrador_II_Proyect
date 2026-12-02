alter table accounts drop constraint accounts_status_check;
alter table accounts add constraint accounts_status_check
    check (status in ('ACTIVE', 'INACTIVE', 'SUSPENDED', 'CLOSED'));

alter table account_status_history drop constraint account_status_history_previous_status_check;
alter table account_status_history add constraint account_status_history_previous_status_check
    check (previous_status in ('ACTIVE', 'INACTIVE', 'SUSPENDED', 'CLOSED'));

alter table account_status_history drop constraint account_status_history_new_status_check;
alter table account_status_history add constraint account_status_history_new_status_check
    check (new_status in ('ACTIVE', 'INACTIVE', 'SUSPENDED', 'CLOSED'));
