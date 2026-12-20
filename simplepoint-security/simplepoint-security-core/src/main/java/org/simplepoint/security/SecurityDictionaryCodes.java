package org.simplepoint.security;

/**
 * Dictionary codes owned by the security domain.
 */
public final class SecurityDictionaryCodes {

  /** Dictionary code for the resource scopes supported by the authorization model. */
  public static final String RESOURCE_SCOPE_TYPE = "resource.scope.type";

  /** Dictionary code for unified resource node types. */
  public static final String RESOURCE_TYPE = "resource.type";

  /** Dictionary code for route rendering kinds on navigation resources. */
  public static final String RESOURCE_ROUTE_KIND = "resource.route.kind";

  /** Dictionary code for delegated PLATFORM control-plane roles. */
  public static final String PLATFORM_ROLE = "platform.role";

  /** Dictionary code for delegated SYSTEM control-plane roles. */
  public static final String SYSTEM_ROLE = "system.role";

  /** Dictionary code for security audit actions on platform and system accounts. */
  public static final String PLATFORM_AUDIT_ACTION = "platform.audit.action";

  /** Dictionary code for user profile gender values. */
  public static final String USER_GENDER = "user.gender";

  /** Dictionary code for permission automation execution statuses. */
  public static final String PERMISSION_AUTOMATION_STATUS = "permission.automation.status";

  /** Dictionary code for permission automation source modules. */
  public static final String PERMISSION_AUTOMATION_SOURCE = "permission.automation.source";

  private SecurityDictionaryCodes() {
  }
}
