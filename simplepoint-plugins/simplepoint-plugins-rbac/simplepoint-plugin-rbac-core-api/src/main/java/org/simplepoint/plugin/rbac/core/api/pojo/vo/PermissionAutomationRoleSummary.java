package org.simplepoint.plugin.rbac.core.api.pojo.vo;

/** Minimal tenant role descriptor returned by permission automation inspection and validation. */
public record PermissionAutomationRoleSummary(
    String id, String roleName, String authority, boolean protectedAdmin) {}
