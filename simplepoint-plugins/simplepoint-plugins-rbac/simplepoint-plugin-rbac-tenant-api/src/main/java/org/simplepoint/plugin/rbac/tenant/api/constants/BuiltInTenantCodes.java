package org.simplepoint.plugin.rbac.tenant.api.constants;

/**
 * Stable codes used by the built-in tenant workspace bootstrap.
 */
public final class BuiltInTenantCodes {

  public static final String CORE_APPLICATION = "simplepoint-core";

  public static final String AI_APPLICATION = "simplepoint-ai";

  public static final String APP_APPLICATION = "simplepoint-app";

  public static final String WORKFLOW_APPLICATION = "simplepoint-workflow";

  public static final String SCHEDULER_APPLICATION = "simplepoint-scheduler";

  public static final String STORAGE_APPLICATION = "simplepoint-storage";

  /** Explicit public distribution policy; publicAccess alone never makes a resource a tenant entitlement. */
  public static final java.util.Set<String> BASELINE_APPLICATIONS = java.util.Set.of(CORE_APPLICATION, STORAGE_APPLICATION);

  public static final String ORGANIZATION_PACKAGE = "simplepoint-standard";

  public static final String PERSONAL_PACKAGE = "simplepoint-personal";

  public static final String OWNER_ROLE_AUTHORITY = "ROLE_TENANT_OWNER";

  public static final String ADMIN_ROLE_AUTHORITY = "ROLE_TENANT_ADMIN";

  public static final String MEMBER_ROLE_AUTHORITY = "ROLE_TENANT_MEMBER";

  private BuiltInTenantCodes() {
  }
}
