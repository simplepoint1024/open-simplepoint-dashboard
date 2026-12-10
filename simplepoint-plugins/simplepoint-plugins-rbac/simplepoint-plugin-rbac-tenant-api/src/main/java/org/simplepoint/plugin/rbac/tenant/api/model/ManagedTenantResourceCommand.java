package org.simplepoint.plugin.rbac.tenant.api.model;

import org.simplepoint.security.entity.ResourceType;

/** Idempotent declaration of one service-owned tenant resource. */
public record ManagedTenantResourceCommand(
    String tenantId,
    String managedKey,
    String resourceCode,
    String name,
    ResourceType type,
    String parentManagedKey,
    String platformParentCode,
    String hostResourceCode,
    String path,
    String icon,
    Integer sort,
    String description,
    org.simplepoint.api.locale.LocalizedText nameLocalization,
    String navigationRootKey,
    Long navigationRevision) {
  /** Stable public identity for a managed declaration, available while its drafts are authored. */
  public static String stableId(String tenantId, String owner, String managedKey) {
    return java.util
        .UUID
        .nameUUIDFromBytes(
            (tenantId + "\u0000" + owner + "\u0000" + managedKey)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8))
        .toString();
  }

  /** Creates a managed tenant resource command without localization or navigation revision metadata. */
  public ManagedTenantResourceCommand(
      String tenantId,
      String managedKey,
      String resourceCode,
      String name,
      ResourceType type,
      String parentManagedKey,
      String platformParentCode,
      String hostResourceCode,
      String path,
      String icon,
      Integer sort,
      String description) {
    this(
        tenantId,
        managedKey,
        resourceCode,
        name,
        type,
        parentManagedKey,
        platformParentCode,
        hostResourceCode,
        path,
        icon,
        sort,
        description,
        null,
        null,
        null);
  }
}
