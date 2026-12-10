package com.example.permission;

/** Test fixture record annotated with {@link org.simplepoint.core.permission.PermissionModel}. */
@org.simplepoint.core.permission.PermissionModel(page = "extension.view")
public record ExtensionRecord(String name, String secret) {}
