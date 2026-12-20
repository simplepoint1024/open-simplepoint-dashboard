-- Migrate legacy application entry homepages to canonical routes.
UPDATE simpoint_saas_applications
SET homepage = '/ai/workbench/providers'
WHERE homepage IN ('/ai', '/ai/workbench');

UPDATE simpoint_saas_applications
SET homepage = '/my/todos'
WHERE homepage = '/workflow/tasks';

-- Migrate tenant resource host/TenantHome legacy components to explicit host components.
UPDATE simpoint_saas_tenant_resources
SET component = 'host/TenantResources'
WHERE component = 'host/TenantHome' AND path = '/tenant/resources';

UPDATE simpoint_saas_tenant_resources
SET component = 'host/TenantPackages'
WHERE component = 'host/TenantHome' AND path = '/tenant/packages';

UPDATE simpoint_saas_tenant_resources
SET component = 'host/TenantSettings'
WHERE component = 'host/TenantHome';

-- Migrate active role resource grants from retired compatibility codes to canonical codes.
UPDATE simpoint_ac_role_resource_grants g
SET resource_code = 'workflow.tasks.handle'
WHERE g.resource_code = 'workflow.tasks.view'
  AND g.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_ac_role_resource_grants existing
    WHERE existing.tenant_id = g.tenant_id
      AND existing.role_id = g.role_id
      AND existing.resource_code = 'workflow.tasks.handle'
      AND existing.deleted_at IS NULL
  );

UPDATE simpoint_ac_role_resource_grants g
SET resource_code = 'workflow.instances.participate'
WHERE g.resource_code = 'workflow.instances.started.view'
  AND g.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_ac_role_resource_grants existing
    WHERE existing.tenant_id = g.tenant_id
      AND existing.role_id = g.role_id
      AND existing.resource_code = 'workflow.instances.participate'
      AND existing.deleted_at IS NULL
  );

UPDATE simpoint_ac_role_resource_grants g
SET resource_code = 'mail.messages.view'
WHERE g.resource_code = 'mail.management.view'
  AND g.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_ac_role_resource_grants existing
    WHERE existing.tenant_id = g.tenant_id
      AND existing.role_id = g.role_id
      AND existing.resource_code = 'mail.messages.view'
      AND existing.deleted_at IS NULL
  );

UPDATE simpoint_ac_role_resource_grants g
SET resource_code = 'mail.messages.send'
WHERE g.resource_code = 'mail.manage'
  AND g.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1 FROM simpoint_ac_role_resource_grants existing
    WHERE existing.tenant_id = g.tenant_id
      AND existing.role_id = g.role_id
      AND existing.resource_code = 'mail.messages.send'
      AND existing.deleted_at IS NULL
  );

-- Remove remaining retired role grants and application-resource links.
DELETE FROM simpoint_ac_role_resource_grants
WHERE resource_code IN (
  'contacts.view',
  'attendance.view',
  'workspace.security.view',
  'mail.management.view',
  'mail.manage',
  'monitoring.view',
  'workflow.tasks.view',
  'workflow.instances.started.view'
);

DELETE FROM simpoint_saas_application_resource_rel
WHERE resource_code IN (
  'contacts.view',
  'attendance.view',
  'workspace.security.view',
  'mail.management.view',
  'mail.manage',
  'monitoring.view',
  'workflow.tasks.view',
  'workflow.instances.started.view'
);

DELETE FROM simpoint_saas_tenant_resource_credits c
WHERE EXISTS (
  SELECT 1 FROM simpoint_saas_tenant_resources tr
  WHERE tr.tenant_id = c.tenant_id
    AND tr.id = c.resource_id
    AND tr.code IN (
      'contacts.view',
      'attendance.view',
      'workspace.security.view',
      'mail.management.view',
      'mail.manage',
      'monitoring.view',
      'workflow.tasks.view',
      'workflow.instances.started.view'
    )
);

DELETE FROM simpoint_saas_tenant_resource_entitlements e
WHERE EXISTS (
  SELECT 1 FROM simpoint_saas_tenant_resources tr
  WHERE tr.tenant_id = e.tenant_id
    AND tr.id = e.resource_id
    AND tr.code IN (
      'contacts.view',
      'attendance.view',
      'workspace.security.view',
      'mail.management.view',
      'mail.manage',
      'monitoring.view',
      'workflow.tasks.view',
      'workflow.instances.started.view'
    )
);

UPDATE simpoint_saas_tenant_resources child
SET parent_id = NULL
WHERE child.parent_id IS NOT NULL
  AND EXISTS (
    SELECT 1 FROM simpoint_saas_tenant_resources parent
    WHERE parent.tenant_id = child.tenant_id
      AND parent.id = child.parent_id
      AND parent.code IN (
        'contacts.view',
        'attendance.view',
        'workspace.security.view',
        'mail.management.view',
        'mail.manage',
        'monitoring.view',
        'workflow.tasks.view',
        'workflow.instances.started.view'
      )
  );

DELETE FROM simpoint_saas_tenant_resources
WHERE code IN (
  'contacts.view',
  'attendance.view',
  'workspace.security.view',
  'mail.management.view',
  'mail.manage',
  'monitoring.view',
  'workflow.tasks.view',
  'workflow.instances.started.view'
);
