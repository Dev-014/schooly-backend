ALTER TABLE fee_due
    ADD COLUMN due_reminder_for_date DATE,
    ADD COLUMN overdue_alert_for_date DATE;

CREATE INDEX idx_fee_due_notification_date_id ON fee_due (due_date, id);
