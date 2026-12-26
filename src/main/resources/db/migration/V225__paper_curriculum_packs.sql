CREATE TABLE paper_curriculum_packs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pack_key VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    curriculum VARCHAR(152) NOT NULL UNIQUE,
    configuration JSONB NOT NULL,
    author_id BIGINT NOT NULL REFERENCES users(id),
    published_by BIGINT REFERENCES users(id),
    published_at TIMESTAMPTZ
);

ALTER TABLE paper_bank_questions
    ADD COLUMN curriculum_pack_id BIGINT REFERENCES paper_curriculum_packs(id) ON DELETE RESTRICT,
    ADD COLUMN pack_item_key VARCHAR(80),
    ADD CONSTRAINT paper_bank_pack_item UNIQUE (curriculum_pack_id, pack_item_key),
    ADD CONSTRAINT paper_bank_pack_central CHECK (
        (curriculum_pack_id IS NULL AND pack_item_key IS NULL)
        OR (curriculum_pack_id IS NOT NULL AND pack_item_key IS NOT NULL AND bank = 'CENTRAL'));

CREATE TABLE paper_curriculum_adoptions (
    school_id BIGINT NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
    class_id BIGINT NOT NULL REFERENCES class(id) ON DELETE CASCADE,
    subject_id BIGINT NOT NULL REFERENCES subjects(id) ON DELETE CASCADE,
    curriculum_pack_id BIGINT NOT NULL REFERENCES paper_curriculum_packs(id) ON DELETE RESTRICT,
    configured_by BIGINT NOT NULL REFERENCES users(id),
    PRIMARY KEY (school_id, class_id, subject_id)
);
