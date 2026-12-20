-- Adds permission_policy_mode (STANDARD / ACCESS_ONLY) to platform and tenant resources
-- and aligns existing published portals and analytics cockpits to pure ACCESS_ONLY mode.

alter table simpoint_ac_resources
    add column if not exists permission_policy_mode varchar(24) not null default 'STANDARD';

alter table simpoint_saas_tenant_resources
    add column if not exists permission_policy_mode varchar(24) not null default 'STANDARD';

-- Published portals and analytics cockpits are ACCESS_ONLY resources (no field/data/action policies).
update simpoint_saas_tenant_resources
   set permission_policy_mode = 'ACCESS_ONLY',
       permission_metadata = null
 where (managed_owner = 'portal' and type = 'PAGE')
    or (managed_owner = 'app' and type = 'PAGE' and managed_key like 'analytics:dashboard:%')
    or (managed_owner = 'plugin' and type in ('FEATURE', 'PAGE'));

-- Retire legacy auto-generated .view/.customize (portal) and .view/.drill (cockpit) ACTION children.
update simpoint_saas_tenant_resources
   set enabled = false,
       formally_offline = true
 where type = 'ACTION'
   and (
     (managed_owner = 'portal' and (managed_key like '%:view' or managed_key like '%:customize'))
     or (managed_owner = 'app' and managed_key like 'analytics:dashboard:%' and (managed_key like '%:view' or managed_key like '%:drill'))
   );
