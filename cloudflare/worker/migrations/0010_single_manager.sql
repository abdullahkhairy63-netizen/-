-- The platform has one owner and at most one delegated administrator/manager.
CREATE UNIQUE INDEX IF NOT EXISTS idx_single_platform_administrator
ON staff(role) WHERE role = 'administrator';
