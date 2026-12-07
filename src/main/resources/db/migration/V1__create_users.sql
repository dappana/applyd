CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email VARCHAR(255) UNIQUE NOT NULL,
    google_sub VARCHAR(255) UNIQUE NOT NULL,
    encrypted_refresh_token TEXT NOT NULL,   -- AES-256-GCM encrypted Google refresh token
    root_folder_id VARCHAR(255) NOT NULL,    -- Google Drive ID of "Job Tracker" folder
    tracker_sheet_id VARCHAR(255) NOT NULL,  -- Google Drive ID of "Job Applications Tracker" Sheet
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
