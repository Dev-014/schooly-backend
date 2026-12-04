-- V197: Configurable manager & hierarchy-based leave approval enhancements
-- 1. Add reporting_manager_id to staff with self-referential FK
ALTER TABLE public.staff
    ADD COLUMN IF NOT EXISTS reporting_manager_id BIGINT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_staff_reporting_manager'
    ) THEN
        ALTER TABLE public.staff
            ADD CONSTRAINT fk_staff_reporting_manager
                FOREIGN KEY (reporting_manager_id) REFERENCES public.staff(id) ON DELETE SET NULL;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_staff_school_reporting_manager
    ON public.staff (school_id, reporting_manager_id);

-- 2. Add optional department_id scoping to leave_approval_configs
ALTER TABLE public.leave_approval_configs
    ADD COLUMN IF NOT EXISTS department_id BIGINT;

CREATE INDEX IF NOT EXISTS idx_leave_approval_cfg_school_dept
    ON public.leave_approval_configs (school_id, department_id, is_active);

-- 3. Track current_approval_level and unpaid_days on staff_leaves
ALTER TABLE public.staff_leaves
    ADD COLUMN IF NOT EXISTS current_approval_level INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS unpaid_days NUMERIC(6,2) NOT NULL DEFAULT 0;
