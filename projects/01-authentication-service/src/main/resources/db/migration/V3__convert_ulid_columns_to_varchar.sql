DO $$
BEGIN
    -- Convert session_id and user_id columns in auth.session
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'auth'
          AND table_name = 'session'
          AND column_name = 'session_id'
          AND data_type = 'character'
    ) THEN
        ALTER TABLE auth.session
            ALTER COLUMN session_id TYPE VARCHAR(26) USING TRIM(session_id);
    END IF;

    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'auth'
          AND table_name = 'session'
          AND column_name = 'user_id'
          AND data_type = 'character'
    ) THEN
        ALTER TABLE auth.session
            ALTER COLUMN user_id TYPE VARCHAR(26) USING TRIM(user_id);
    END IF;

    -- Convert token_id and session_id columns in auth.refresh_token
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'auth'
          AND table_name = 'refresh_token'
          AND column_name = 'token_id'
          AND data_type = 'character'
    ) THEN
        ALTER TABLE auth.refresh_token
            ALTER COLUMN token_id TYPE VARCHAR(26) USING TRIM(token_id);
    END IF;

    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'auth'
          AND table_name = 'refresh_token'
          AND column_name = 'session_id'
          AND data_type = 'character'
    ) THEN
        ALTER TABLE auth.refresh_token
            ALTER COLUMN session_id TYPE VARCHAR(26) USING TRIM(session_id);
    END IF;

    -- Convert event_id column in auth.outbox_event
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'auth'
          AND table_name = 'outbox_event'
          AND column_name = 'event_id'
          AND data_type = 'character'
    ) THEN
        ALTER TABLE auth.outbox_event
            ALTER COLUMN event_id TYPE VARCHAR(26) USING TRIM(event_id);
    END IF;
END
$$;
