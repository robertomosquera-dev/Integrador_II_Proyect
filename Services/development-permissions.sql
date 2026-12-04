-- Existing authorization contracts only. No users/admins, assignments or domain events.
BEGIN;
LOCK TABLE permissions IN SHARE ROW EXCLUSIVE MODE;
INSERT INTO permissions (id,name,target)
SELECT gen_random_uuid(),name,target::permission_target
FROM (VALUES
 ('users.read','USER'),
 ('users.update','USER'),
 ('users.status.update','USER'),
 ('admins.read','ADMIN'),
 ('admins.create','ADMIN'),
 ('users.status.manage','ADMIN'),
 ('permissions.read','ADMIN')
) AS required(name,target)
WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.name=required.name);
COMMIT;
