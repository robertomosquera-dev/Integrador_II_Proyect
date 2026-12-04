SELECT format('CREATE DATABASE %I', name)
FROM (VALUES ('users_bank'), ('account_service'), ('transaction'), ('notification_service')) AS required(name)
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = name)
\gexec
