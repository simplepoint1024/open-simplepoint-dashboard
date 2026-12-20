-- Ensure every role granted canonical workflow participation / task handling features also receives
-- the corresponding child workflow action grants (start/cancel instances, claim/complete tasks).

INSERT INTO simpoint_ac_role_resource_grants (
  id,
  tenant_id,
  role_id,
  resource_code,
  page_policy,
  created_at,
  updated_at
)
SELECT
  gen_random_uuid()::text,
  g.tenant_id,
  g.role_id,
  child.code,
  false,
  now(),
  now()
FROM (
  SELECT DISTINCT tenant_id, role_id, resource_code
  FROM simpoint_ac_role_resource_grants
  WHERE deleted_at IS NULL
    AND resource_code IN ('workflow.instances.participate', 'workflow.tasks.handle')
) g
JOIN simpoint_ac_roles r
  ON r.id = g.role_id
  AND r.deleted_at IS NULL
JOIN (VALUES
  ('workflow.instances.participate', 'workflow.instances.start'),
  ('workflow.instances.participate', 'workflow.instances.cancel'),
  ('workflow.tasks.handle', 'workflow.tasks.claim'),
  ('workflow.tasks.handle', 'workflow.tasks.complete')
) AS child(parent_code, code)
  ON child.parent_code = g.resource_code
JOIN simpoint_saas_tenant_resources tr
  ON tr.tenant_id = g.tenant_id
  AND tr.code = child.code
  AND tr.enabled = true
  AND tr.formally_offline = false
WHERE NOT EXISTS (
  SELECT 1
  FROM simpoint_ac_role_resource_grants existing
  WHERE existing.tenant_id = g.tenant_id
    AND existing.role_id = g.role_id
    AND existing.resource_code = child.code
    AND existing.deleted_at IS NULL
);

UPDATE simpoint_saas_tenants
SET authorization_version = COALESCE(authorization_version, 0) + 1
WHERE tenant_type = 'ORGANIZATION'
  AND deleted_at IS NULL
  AND id IN (
    SELECT DISTINCT tenant_id
    FROM simpoint_ac_role_resource_grants
    WHERE deleted_at IS NULL
      AND resource_code IN ('workflow.instances.start', 'workflow.tasks.complete')
  );
