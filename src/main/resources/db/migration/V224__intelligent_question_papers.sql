CREATE TABLE paper_syllabus_objectives (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    school_id BIGINT REFERENCES schools(id) ON DELETE CASCADE,
    class_id BIGINT REFERENCES class(id) ON DELETE RESTRICT,
    subject_id BIGINT REFERENCES subjects(id) ON DELETE RESTRICT,
    academic_year_id BIGINT REFERENCES academic_years(id) ON DELETE RESTRICT,
    board_code VARCHAR(50) NOT NULL,
    grade_code VARCHAR(50) NOT NULL,
    subject_code VARCHAR(50) NOT NULL,
    chapter_code VARCHAR(50) NOT NULL,
    chapter_title VARCHAR(150) NOT NULL,
    objective_code VARCHAR(50) NOT NULL,
    objective_text VARCHAR(2000) NOT NULL,
    source_reference VARCHAR(400) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    CHECK ((school_id IS NULL AND class_id IS NULL AND subject_id IS NULL AND academic_year_id IS NULL)
        OR (school_id IS NOT NULL AND class_id IS NOT NULL AND subject_id IS NOT NULL AND academic_year_id IS NOT NULL))
);
CREATE UNIQUE INDEX paper_syllabus_local_key ON paper_syllabus_objectives
    (school_id, class_id, subject_id, academic_year_id, board_code, grade_code, subject_code, chapter_code, objective_code)
    WHERE school_id IS NOT NULL;
CREATE INDEX paper_syllabus_reuse_key ON paper_syllabus_objectives
    (school_id, class_id, subject_id, board_code, grade_code, subject_code, chapter_code, objective_code)
    WHERE school_id IS NOT NULL;
CREATE UNIQUE INDEX paper_syllabus_central_key ON paper_syllabus_objectives
    (board_code, grade_code, subject_code, chapter_code, objective_code) WHERE school_id IS NULL;

CREATE TABLE paper_bank_questions (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    objective_id BIGINT NOT NULL REFERENCES paper_syllabus_objectives(id) ON DELETE CASCADE,
    bank VARCHAR(10) NOT NULL CHECK (bank IN ('CENTRAL', 'SCHOOL', 'TEACHER')),
    author_id BIGINT NOT NULL REFERENCES users(id),
    status VARCHAR(10) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'APPROVED', 'RETIRED')),
    reviewed_by BIGINT REFERENCES users(id),
    reviewed_at TIMESTAMPTZ,
    origin VARCHAR(6) NOT NULL DEFAULT 'MANUAL' CHECK (origin IN ('MANUAL','AI')),
    content JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX paper_bank_objective_idx ON paper_bank_questions (objective_id, status, id);

CREATE TABLE paper_editions (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    school_id BIGINT NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
    class_id BIGINT NOT NULL REFERENCES class(id) ON DELETE RESTRICT,
    subject_id BIGINT NOT NULL REFERENCES subjects(id) ON DELETE RESTRICT,
    academic_year_id BIGINT NOT NULL REFERENCES academic_years(id) ON DELETE RESTRICT,
    exam_setup_id BIGINT REFERENCES exam_setups(id) ON DELETE RESTRICT,
    author_id BIGINT NOT NULL REFERENCES users(id),
    previous_id BIGINT REFERENCES paper_editions(id) ON DELETE SET NULL,
    title VARCHAR(150) NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'APPROVED', 'SUPERSEDED')),
    reviewed_by BIGINT REFERENCES users(id),
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    snapshot JSONB NOT NULL
);
CREATE INDEX paper_editions_scope_idx ON paper_editions
    (school_id, class_id, subject_id, academic_year_id, id DESC);

CREATE TABLE paper_question_usage (
    paper_id BIGINT NOT NULL REFERENCES paper_editions(id) ON DELETE CASCADE,
    question_id BIGINT NOT NULL REFERENCES paper_bank_questions(id) ON DELETE RESTRICT,
    set_number INTEGER NOT NULL,
    question_number INTEGER NOT NULL,
    PRIMARY KEY (paper_id, set_number, question_number, question_id)
);
CREATE INDEX paper_usage_question_idx ON paper_question_usage (question_id, paper_id);

CREATE TABLE paper_ai_daily_requests (
    school_id BIGINT NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
    usage_day DATE NOT NULL,
    calls INTEGER NOT NULL CHECK (calls > 0),
    last_started_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (school_id, usage_day)
);

INSERT INTO permission_definitions (id, permission_key, module_key, resource_key, action_key,
    name, description, supported_scope_types, audience, is_sensitive, is_system_permission)
SELECT 'perm_exam_papers_' || action, 'exams_results.papers.' || action, 'EXAMS_RESULTS', 'papers',
    action, name, name, '["school","class"]'::jsonb, '["staff"]'::jsonb, true, true
FROM (VALUES
    ('view', 'View question papers'),
    ('edit', 'Author questions and generate papers'),
    ('review', 'Approve questions and papers'),
    ('syllabus', 'Manage paper syllabus objectives')
) AS permissions(action, name);

INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, roles.id, permissions.id,
    CASE WHEN roles.id = 'role_teacher_global' THEN 'class' ELSE 'school' END, '{}'::jsonb
FROM roles CROSS JOIN permission_definitions permissions
WHERE permissions.resource_key = 'papers' AND permissions.module_key = 'EXAMS_RESULTS'
  AND (roles.id IN ('role_school_admin_global', 'role_super_admin_global')
    OR (roles.id = 'role_teacher_global' AND permissions.action_key IN ('view', 'edit', 'review')))
ON CONFLICT DO NOTHING;
