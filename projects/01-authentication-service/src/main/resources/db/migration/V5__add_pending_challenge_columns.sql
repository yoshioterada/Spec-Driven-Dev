ALTER TABLE auth.mfa_method
    ADD COLUMN IF NOT EXISTS pending_challenge_ciphertext VARCHAR(512),
    ADD COLUMN IF NOT EXISTS pending_challenge_iv VARCHAR(64),
    ADD COLUMN IF NOT EXISTS pending_challenge_expires_at TIMESTAMPTZ;
