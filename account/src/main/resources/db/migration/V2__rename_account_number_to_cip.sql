alter table products rename column account_number to cip;
alter table products rename constraint uk_products_account_number to uk_products_cip;

alter table account_movements rename column counterparty_account_number to counterparty_cip;
