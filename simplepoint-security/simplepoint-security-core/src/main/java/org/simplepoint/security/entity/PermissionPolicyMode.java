package org.simplepoint.security.entity;

/**
 * Authorization granularity policy for a registered platform or tenant resource.
 *
 * <ul>
 *   <li>{@link #STANDARD}: ordinary business page or resource supporting optional field
 *       permissions, data scopes, and child {@code ACTION} resources.
 *   <li>{@link #ACCESS_ONLY}: pure access-control resource (plugins, published portals, published
 *       analytics cockpits) that controls visibility/entry only — never carries field permissions,
 *       independent data scopes, or child {@code ACTION} resources.
 * </ul>
 */
public enum PermissionPolicyMode {
  STANDARD,
  ACCESS_ONLY
}
