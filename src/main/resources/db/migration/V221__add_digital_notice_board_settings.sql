ALTER TABLE cms_settings
    ADD COLUMN IF NOT EXISTS notice_board_code VARCHAR(64),
    ADD COLUMN IF NOT EXISTS notice_board_theme_id INTEGER DEFAULT 6,
    ADD COLUMN IF NOT EXISTS notice_board_enabled BOOLEAN DEFAULT TRUE;

CREATE UNIQUE INDEX IF NOT EXISTS idx_cms_settings_notice_board_code
    ON cms_settings (notice_board_code)
    WHERE notice_board_code IS NOT NULL;
