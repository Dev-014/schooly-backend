CREATE TABLE school_gateway_credential (
    id uuid PRIMARY KEY,
    school_id bigint NOT NULL REFERENCES schools(id),
    provider text NOT NULL CHECK (provider = 'RAZORPAY'),
    mode text NOT NULL CHECK (mode IN ('TEST', 'LIVE')),
    key_id text NOT NULL,
    api_secret text NOT NULL,
    webhook_secret text NOT NULL,
    status text NOT NULL CHECK (status IN ('PENDING', 'ACTIVE', 'RETIRED')),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX school_gateway_live_state
    ON school_gateway_credential (school_id, provider, mode, status)
    WHERE status IN ('ACTIVE', 'PENDING');

CREATE TABLE school_gateway_audit (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    credential_id uuid NOT NULL REFERENCES school_gateway_credential(id),
    actor_user_id bigint,
    action text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE fee_payment ADD COLUMN gateway_credential_id uuid REFERENCES school_gateway_credential(id);
CREATE UNIQUE INDEX fee_payment_byog_order
    ON fee_payment (gateway_credential_id, gateway_order_id)
    WHERE gateway_credential_id IS NOT NULL;

CREATE TABLE fee_payment_selected_due (
    payment_id bigint NOT NULL REFERENCES fee_payment(id),
    fee_due_id bigint NOT NULL REFERENCES fee_due(id),
    PRIMARY KEY (payment_id, fee_due_id)
);

INSERT INTO permission_definitions (id, permission_key, module_key, resource_key, action_key, name, description,
    supported_scope_types, audience, requires_assignment, is_sensitive, is_system_permission, is_active)
VALUES
    ('perm_settings_payment_settings_view', 'settings.payment_settings.view', 'SETTINGS', 'payment_settings', 'view',
     'View Payment Settings', 'View the school payment gateway status', '["school"]', '["staff"]', false, false, true, true),
    ('perm_settings_payment_settings_manage', 'settings.payment_settings.manage', 'SETTINGS', 'payment_settings', 'manage',
     'Manage Payment Settings', 'Connect, replace or disconnect the school payment gateway', '["school"]', '["staff"]', false, true, true, true);

INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, 'role_school_admin_global', id, 'school', '{}'::jsonb
FROM permission_definitions WHERE resource_key = 'payment_settings' AND module_key = 'SETTINGS';
