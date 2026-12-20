ALTER TABLE staff
ADD COLUMN shared_password INTEGER NOT NULL DEFAULT 0
CHECK (shared_password IN (0, 1));
