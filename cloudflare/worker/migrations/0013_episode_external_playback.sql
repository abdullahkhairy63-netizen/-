-- Allow an administrator-managed direct HTTPS playback source for post-cutoff episodes.
ALTER TABLE catalog_entries ADD COLUMN external_playback_url TEXT;
