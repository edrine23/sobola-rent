-- V013: a member's profile photo (M6). The file lives in the files module (stored_file); the
-- account only points at it. Nullable, so the previous release's code is unaffected.
ALTER TABLE user_account ADD COLUMN photo_file_id UUID REFERENCES stored_file (id);
