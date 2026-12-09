ALTER TABLE school_gateway_credential
    ADD COLUMN platform_managed boolean NOT NULL DEFAULT false,
    DROP CONSTRAINT school_gateway_credential_status_check,
    ADD CONSTRAINT school_gateway_credential_status_check
        CHECK (status IN ('PENDING', 'ACTIVE', 'RETIRED', 'PLATFORM')),
    ALTER COLUMN key_id DROP NOT NULL,
    ALTER COLUMN api_secret DROP NOT NULL,
    ALTER COLUMN webhook_secret DROP NOT NULL,
    ADD CONSTRAINT school_gateway_credential_source CHECK (
        (platform_managed AND key_id IS NULL AND api_secret IS NULL AND webhook_secret IS NULL)
        OR (NOT platform_managed AND key_id IS NOT NULL AND api_secret IS NOT NULL AND webhook_secret IS NOT NULL)
    ),
    ADD CONSTRAINT school_gateway_platform_status
        CHECK (NOT platform_managed AND status <> 'PLATFORM'
            OR platform_managed AND status IN ('PLATFORM', 'RETIRED'));

DROP INDEX school_gateway_live_state;
CREATE UNIQUE INDEX school_gateway_live_state
    ON school_gateway_credential (school_id, provider, mode, (CASE WHEN status = 'PLATFORM' THEN 'ACTIVE' ELSE status END))
    WHERE status IN ('ACTIVE', 'PENDING', 'PLATFORM');

-- Man Mandir already collects through the platform's existing Razorpay merchant.
-- Match both identifiers, and preserve any school connection already configured.
WITH mapped AS (
    INSERT INTO school_gateway_credential (id, school_id, provider, mode, status, platform_managed)
    SELECT 'ffc96787-5d0e-4e11-aae9-181023bf1dc0', school.id, 'RAZORPAY', 'LIVE', 'PLATFORM', true
    FROM schools school
    WHERE school.id = 1000 AND school.code = 'man'
      AND NOT EXISTS (
          SELECT 1 FROM school_gateway_credential credential
          WHERE credential.school_id = school.id AND credential.mode = 'LIVE'
      )
    RETURNING id
)
INSERT INTO school_gateway_audit (credential_id, action)
SELECT id, 'MAPPED_PLATFORM' FROM mapped;
