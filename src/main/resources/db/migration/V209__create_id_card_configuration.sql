CREATE TABLE IF NOT EXISTS id_card_configurations (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL UNIQUE,
    student_config_json TEXT NOT NULL,
    staff_config_json TEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
