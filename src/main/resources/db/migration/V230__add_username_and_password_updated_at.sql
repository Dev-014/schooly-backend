-- Add username and password_updated_at columns to public.users for unified password login
ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS username character varying(100),
    ADD COLUMN IF NOT EXISTS password_updated_at timestamp without time zone;

-- Case-insensitive unique username (allows NULL/empty until assigned)
CREATE UNIQUE INDEX IF NOT EXISTS ux_users_username_lower
    ON public.users (LOWER(username))
    WHERE username IS NOT NULL AND username <> '';

-- Case-insensitive email lookup index for credential login & forgot password
CREATE INDEX IF NOT EXISTS ix_users_email_lower
    ON public.users (LOWER(email))
    WHERE email IS NOT NULL AND email <> '';

-- Speed up lookup/invalidation of pending password reset tokens by user
CREATE INDEX IF NOT EXISTS ix_prt_user_status
    ON public.password_reset_tokens (user_id, status);
