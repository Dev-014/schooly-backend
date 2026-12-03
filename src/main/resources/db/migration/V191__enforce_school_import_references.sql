ALTER TABLE class ADD CONSTRAINT uq_import_class_school_identity UNIQUE (school_id, id);
ALTER TABLE sections ADD CONSTRAINT uq_import_section_school_class_identity UNIQUE (school_id, class_id, id);
ALTER TABLE academic_years ADD CONSTRAINT uq_import_year_school_identity UNIQUE (school_id, id);
ALTER TABLE school_departments ADD CONSTRAINT uq_import_department_school_identity UNIQUE (school_id, id);
ALTER TABLE school_designations ADD CONSTRAINT uq_import_designation_school_identity UNIQUE (school_id, id);

-- Enforce tenant integrity for new writes while old inconsistent links are audited separately.
ALTER TABLE sections ADD CONSTRAINT fk_import_section_class_school
    FOREIGN KEY (school_id, class_id) REFERENCES class (school_id, id) NOT VALID;
ALTER TABLE student ADD CONSTRAINT fk_import_student_class_school
    FOREIGN KEY (school_id, class_id) REFERENCES class (school_id, id) NOT VALID;
ALTER TABLE student ADD CONSTRAINT fk_import_student_section_school
    FOREIGN KEY (school_id, class_id, section_id) REFERENCES sections (school_id, class_id, id)
    ON DELETE SET NULL (section_id) NOT VALID;
ALTER TABLE student ADD CONSTRAINT fk_import_student_year_school
    FOREIGN KEY (school_id, academic_year_id) REFERENCES academic_years (school_id, id)
    ON DELETE SET NULL (academic_year_id) NOT VALID;
ALTER TABLE staff ADD CONSTRAINT fk_import_staff_department_school
    FOREIGN KEY (school_id, department_id) REFERENCES school_departments (school_id, id)
    ON DELETE SET NULL (department_id) NOT VALID;
ALTER TABLE staff ADD CONSTRAINT fk_import_staff_designation_school
    FOREIGN KEY (school_id, designation_id) REFERENCES school_designations (school_id, id)
    ON DELETE SET NULL (designation_id) NOT VALID;
