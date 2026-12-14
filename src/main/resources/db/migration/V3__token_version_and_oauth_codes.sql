-- IMP-04 (D-05, D-16, T-09): sessions can be revoked and Google links are safe.

-- Every JWT carries the user's token version; bumping it (logout, password change or reset) revokes old tokens.
ALTER TABLE users ADD COLUMN IF NOT EXISTS token_version integer NOT NULL DEFAULT 0;

-- Google sign-in now hands the browser a one-time code (type OAUTH_CODE) instead of a JWT in the URL.
-- Drop whatever check constraint guards auth_tokens.type (its name depends on who created the table).
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'auth_tokens'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) ILIKE '%type%'
    LOOP
        EXECUTE format('ALTER TABLE auth_tokens DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE auth_tokens ADD CONSTRAINT auth_tokens_type_check
    CHECK (type IN ('VERIFY_EMAIL', 'RESET_PASSWORD', 'OAUTH_CODE'));

-- Pre-account takeover (D-05): an account linked to Google but never email-verified may carry a password
-- set by someone who registered the address first. Google proved the email, so trust it and drop that password.
-- The owner can set a new password with "Forgot password".
UPDATE users SET password = NULL, is_verified = true, token_version = token_version + 1
WHERE google_id IS NOT NULL AND is_verified = false;
