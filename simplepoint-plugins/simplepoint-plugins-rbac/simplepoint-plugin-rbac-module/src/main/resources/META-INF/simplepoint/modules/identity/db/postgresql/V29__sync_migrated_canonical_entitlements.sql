-- Ensure canonical workflow & package resources migrated/added after initial provisioning
-- are mirrored into simpoint_saas_tenant_resources, active package instance resource sets,
-- and simpoint_saas_tenant_resource_entitlements for every active package tenant.

-- 1. Mirror missing canonical resources into simpoint_saas_tenant_resources for active package tenants.
INSERT INTO simpoint_saas_tenant_resources (
  tenant_id,
  id,
  platform_resource_id,
  target_resource_id,
  parent_id,
  code,
  name,
  type,
  path,
  component,
  route_kind,
  icon,
  sort,
  description,
  enabled,
  grantable,
  local_modified,
  manual_disabled,
  updated_at,
  created_at,
  last_synced_at,
  title,
  scope_types,
  public_access,
  danger,
  source_available,
  baseline_entitled,
  formally_offline,
  lifecycle_generation,
  permission_policy_mode
)
SELECT DISTINCT
  tpi.tenant_id,
  r.id,
  r.id,
  r.id,
  CASE
    WHEN r.parent_id IS NOT NULL AND EXISTS (
      SELECT 1 FROM simpoint_saas_tenant_resources p
      WHERE p.tenant_id = tpi.tenant_id AND p.id = r.parent_id
    ) THEN r.parent_id
    ELSE NULL
  END,
  r.code,
  COALESCE(r.name, r.title, r.code),
  r.type,
  r.path,
  r.component,
  r.route_kind,
  r.icon,
  COALESCE(r.sort, 0),
  r.description,
  true,
  true,
  false,
  false,
  now(),
  now(),
  now(),
  r.title,
  r.scope_types,
  COALESCE(r.public_access, false),
  COALESCE(r.danger, false),
  true,
  false,
  false,
  0,
  COALESCE(r.permission_policy_mode, 'STANDARD')
FROM simpoint_saas_tenant_package_instances tpi
JOIN simpoint_saas_tenants t
  ON t.id = tpi.tenant_id
  AND t.deleted_at IS NULL
  AND t.tenant_type = 'ORGANIZATION'
JOIN simpoint_saas_package_application_rel pa
  ON pa.package_code = tpi.package_code
  AND pa.deleted_at IS NULL
JOIN simpoint_saas_application_resource_rel ar
  ON ar.application_code = pa.application_code
  AND ar.deleted_at IS NULL
JOIN simpoint_ac_resources r
  ON r.code = ar.resource_code
  AND r.deleted_at IS NULL
  AND COALESCE(r.disabled, false) = false
  AND r.type NOT IN ('GROUP', 'MODULE')
  AND r.scope_types LIKE '%TENANT%'
WHERE tpi.state = 'ACTIVE'
  AND r.code IN (
    'workflow.tasks.handle',
    'workflow.instances.participate',
    'ai.workbench.invocations.view',
    'ai.workbench.quotas.view',
    'ai.workbench.quotas.manage',
    'ai.workbench.runtime.pools.view',
    'ai.workbench.runtime.secrets.view',
    'ai.workbench.runtime.workloads.view',
    'dna.runtime.audits.view',
    'dna.runtime.migrations.view',
    'dna.runtime.versions.view'
  )
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_saas_tenant_resources tr
    WHERE tr.tenant_id = tpi.tenant_id AND tr.id = r.id
  )
ON CONFLICT (tenant_id, id) DO NOTHING;

-- 2. Record missing resources on the active package instance (supplemental = false).
INSERT INTO simpoint_saas_tenant_package_instance_resources (
  instance_id,
  resource_id,
  resource_code,
  resource_name,
  supplemental
)
SELECT DISTINCT
  tpi.id,
  r.id,
  r.code,
  COALESCE(r.name, r.title, r.code),
  false
FROM simpoint_saas_tenant_package_instances tpi
JOIN simpoint_saas_tenants t
  ON t.id = tpi.tenant_id
  AND t.deleted_at IS NULL
  AND t.tenant_type = 'ORGANIZATION'
JOIN simpoint_saas_package_application_rel pa
  ON pa.package_code = tpi.package_code
  AND pa.deleted_at IS NULL
JOIN simpoint_saas_application_resource_rel ar
  ON ar.application_code = pa.application_code
  AND ar.deleted_at IS NULL
JOIN simpoint_ac_resources r
  ON r.code = ar.resource_code
  AND r.deleted_at IS NULL
  AND COALESCE(r.disabled, false) = false
  AND r.type NOT IN ('GROUP', 'MODULE')
  AND r.scope_types LIKE '%TENANT%'
JOIN simpoint_saas_tenant_resources tr
  ON tr.tenant_id = tpi.tenant_id
  AND tr.id = r.id
  AND COALESCE(tr.formally_offline, false) = false
WHERE tpi.state = 'ACTIVE'
  AND r.code IN (
    'workflow.tasks.handle',
    'workflow.instances.participate',
    'ai.workbench.invocations.view',
    'ai.workbench.quotas.view',
    'ai.workbench.quotas.manage',
    'ai.workbench.runtime.pools.view',
    'ai.workbench.runtime.secrets.view',
    'ai.workbench.runtime.workloads.view',
    'dna.runtime.audits.view',
    'dna.runtime.migrations.view',
    'dna.runtime.versions.view'
  )
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_saas_tenant_package_instance_resources tpir
    WHERE tpir.instance_id = tpi.id AND tpir.resource_id = r.id
  )
ON CONFLICT DO NOTHING;

-- 3. Grant missing tenant resource entitlements for active package tenants.
INSERT INTO simpoint_saas_tenant_resource_entitlements (
  tenant_id,
  resource_id,
  starts_at,
  expires_at,
  updated_at
)
SELECT
  tpi.tenant_id,
  r.id,
  MIN(COALESCE(tpi.activated_at, now())),
  CAST(NULL AS timestamptz),
  now()
FROM simpoint_saas_tenant_package_instances tpi
JOIN simpoint_saas_tenants t
  ON t.id = tpi.tenant_id
  AND t.deleted_at IS NULL
  AND t.tenant_type = 'ORGANIZATION'
JOIN simpoint_saas_package_application_rel pa
  ON pa.package_code = tpi.package_code
  AND pa.deleted_at IS NULL
JOIN simpoint_saas_application_resource_rel ar
  ON ar.application_code = pa.application_code
  AND ar.deleted_at IS NULL
JOIN simpoint_ac_resources r
  ON r.code = ar.resource_code
  AND r.deleted_at IS NULL
  AND COALESCE(r.disabled, false) = false
  AND r.type NOT IN ('GROUP', 'MODULE')
  AND r.scope_types LIKE '%TENANT%'
JOIN simpoint_saas_tenant_resources tr
  ON tr.tenant_id = tpi.tenant_id
  AND tr.id = r.id
  AND COALESCE(tr.formally_offline, false) = false
WHERE tpi.state = 'ACTIVE'
  AND r.code IN (
    'workflow.tasks.handle',
    'workflow.instances.participate',
    'ai.workbench.invocations.view',
    'ai.workbench.quotas.view',
    'ai.workbench.quotas.manage',
    'ai.workbench.runtime.pools.view',
    'ai.workbench.runtime.secrets.view',
    'ai.workbench.runtime.workloads.view',
    'dna.runtime.audits.view',
    'dna.runtime.migrations.view',
    'dna.runtime.versions.view'
  )
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_saas_tenant_resource_entitlements te
    WHERE te.tenant_id = tpi.tenant_id AND te.resource_id = r.id
  )
GROUP BY tpi.tenant_id, r.id
ON CONFLICT (tenant_id, resource_id) DO NOTHING;

-- 4. Bump authorization_version on affected organization tenants to invalidate stale authority caches.
UPDATE simpoint_saas_tenants
SET authorization_version = COALESCE(authorization_version, 0) + 1
WHERE tenant_type = 'ORGANIZATION'
  AND deleted_at IS NULL
  AND id IN (
    SELECT DISTINCT tenant_id FROM simpoint_saas_tenant_package_instances WHERE state = 'ACTIVE'
  );
