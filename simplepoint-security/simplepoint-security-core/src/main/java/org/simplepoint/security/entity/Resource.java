/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.util.EnumSet;
import java.util.Set;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.security.SecurityDictionaryCodes;
import org.springframework.core.annotation.Order;

/**
 * Unified resource entity.
 *
 * <p>A resource is the single authorization unit used for navigation, product capability, page
 * actions, and API access. Route-specific and API-specific columns are optional and are populated
 * only for resource types that need them.
 */
@Data
@Entity
@JsonInclude(JsonInclude.Include.NON_NULL)
@Table(name = "simpoint_ac_resources")
@EqualsAndHashCode(callSuper = true)
@ButtonDeclarations({
  @ButtonDeclaration(
      title = PublicButtonKeys.ADD_TITLE,
      key = PublicButtonKeys.ADD_KEY,
      icon = Icons.PLUS_CIRCLE,
      sort = 0,
      argumentMaxSize = 1,
      argumentMinSize = 0,
      authority = "resources.create"),
  @ButtonDeclaration(
      title = PublicButtonKeys.EDIT_TITLE,
      key = PublicButtonKeys.EDIT_KEY,
      color = "orange",
      icon = Icons.EDIT,
      sort = 1,
      argumentMinSize = 1,
      argumentMaxSize = 1,
      authority = "resources.edit"),
  @ButtonDeclaration(
      title = PublicButtonKeys.DELETE_TITLE,
      key = PublicButtonKeys.DELETE_KEY,
      color = "danger",
      icon = Icons.MINUS_CIRCLE,
      sort = 2,
      argumentMinSize = 1,
      argumentMaxSize = 10,
      danger = true,
      authority = "resources.delete")
})
@Schema(name = "资源对象", description = "统一描述菜单、页面、功能、操作和接口资源")
@org.simplepoint.core.query.TableQuery({
  @org.simplepoint.core.query.QueryField("code"),
  @org.simplepoint.core.query.QueryField("name"),
  @org.simplepoint.core.query.QueryField("alias"),
  @org.simplepoint.core.query.QueryField("title"),
  @org.simplepoint.core.query.QueryField("label"),
  @org.simplepoint.core.query.QueryField("type"),
  @org.simplepoint.core.query.QueryField("parentId"),
  @org.simplepoint.core.query.QueryField("pluginId"),
  @org.simplepoint.core.query.QueryField("path"),
  @org.simplepoint.core.query.QueryField("component"),
  @org.simplepoint.core.query.QueryField("icon"),
  @org.simplepoint.core.query.QueryField("sort"),
  @org.simplepoint.core.query.QueryField("routeKind"),
  @org.simplepoint.core.query.QueryField("method"),
  @org.simplepoint.core.query.QueryField("pattern"),
  @org.simplepoint.core.query.QueryField("description"),
  @org.simplepoint.core.query.QueryField("publicAccess"),
  @org.simplepoint.core.query.QueryField("requireOrgTenant"),
  @org.simplepoint.core.query.QueryField("grantable"),
  @org.simplepoint.core.query.QueryField("disabled"),
  @org.simplepoint.core.query.QueryField("danger"),
  @org.simplepoint.core.query.QueryField("createdAt"),
  @org.simplepoint.core.query.QueryField("updatedAt"),
  @org.simplepoint.core.query.QueryField("id")
})
@org.simplepoint.core.permission.PermissionModel(data = false)
public class Resource extends BaseEntityImpl<String> {

  public static final String CODE_FIELD = "code";

  @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
  @Column(columnDefinition = "text")
  private String permissionMetadata;

  @Enumerated(EnumType.STRING)
  @Schema(
      title = "i18n:resources.title.permissionPolicyMode",
      description = "i18n:resources.description.permissionPolicyMode",
      hidden = true,
      accessMode = Schema.AccessMode.READ_ONLY)
  @Column(name = "permission_policy_mode", length = 24, nullable = false)
  private PermissionPolicyMode permissionPolicyMode = PermissionPolicyMode.STANDARD;

  @Order(1)
  @Schema(
      title = "i18n:resources.title.code",
      description = "i18n:resources.description.code",
      maxLength = 120,
      minLength = 1,
      example = "users.view",
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  @Column(length = 120, nullable = false, unique = true)
  private String code;

  @Order(0)
  @Schema(
      title = "i18n:resources.title.name",
      description = "i18n:resources.description.name",
      maxLength = 100,
      minLength = 1,
      example = "用户管理",
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  @Column(length = 100, nullable = false)
  private String name;

  @Order(2)
  @Schema(
      title = "i18n:resources.title.alias",
      description = "i18n:resources.description.alias",
      maxLength = 120,
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  @Column(name = "resource_alias", length = 120)
  private String alias;

  @Order(3)
  @Schema(title = "i18n:resources.title.title", description = "i18n:resources.description.title")
  @Column(length = 120)
  private String title;

  @Order(4)
  @Schema(title = "i18n:resources.title.label", description = "i18n:resources.description.label")
  @Column(length = 120)
  private String label;

  @Order(5)
  @Schema(
      title = "i18n:resources.title.type",
      description = "i18n:resources.description.type",
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  @DictionaryField(SecurityDictionaryCodes.RESOURCE_TYPE)
  @Enumerated(EnumType.STRING)
  @Column(length = 32, nullable = false)
  private ResourceType type;

  @Order(6)
  @DictionaryField(SecurityDictionaryCodes.RESOURCE_SCOPE_TYPE)
  @Schema(
      title = "i18n:resources.title.scopeTypes",
      description = "i18n:resources.description.scopeTypes",
      extensions =
          @Extension(
              name = "x-ui",
              properties = {
                @ExtensionProperty(name = "x-list-visible", value = "true"),
                @ExtensionProperty(name = "widget", value = "checkboxes")
              }))
  @Convert(converter = ResourceScopeTypesConverter.class)
  @Column(
      name = "scope_types",
      length = 64,
      nullable = false,
      columnDefinition = "varchar(64) default 'SYSTEM'")
  private Set<ResourceScopeType> scopeTypes;

  @Schema(
      title = "i18n:resources.title.parentId",
      description = "i18n:resources.description.parentId",
      hidden = true)
  @Column(length = 36)
  private String parentId;

  /** Only explicitly shared non-executable directories accept another module's declarations. */
  @Schema(hidden = true)
  @Column(name = "shared_directory")
  private Boolean sharedDirectory;

  @Order(19)
  @Schema(
      title = "i18n:resources.title.pluginId",
      description = "i18n:resources.description.pluginId")
  @Column(length = 128)
  private String pluginId;

  @Order(7)
  @Schema(
      title = "i18n:resources.title.path",
      description = "i18n:resources.description.path",
      maxLength = 200,
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  @Column(length = 200, unique = true)
  private String path;

  @Order(9)
  @Schema(
      title = "i18n:resources.title.component",
      description = "i18n:resources.description.component",
      maxLength = 160,
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  @Column(length = 160)
  private String component;

  @Order(10)
  @Schema(
      title = "i18n:resources.title.icon",
      description = "i18n:resources.description.icon",
      maxLength = 100,
      extensions =
          @Extension(
              name = "x-ui",
              properties = {
                @ExtensionProperty(name = "x-list-visible", value = "true"),
                @ExtensionProperty(name = "widget", value = "IconPicker")
              }))
  @Column(length = 100)
  private String icon;

  @Order(11)
  @Schema(
      title = "i18n:resources.title.sort",
      description = "i18n:resources.description.sort",
      extensions =
          @Extension(
              name = "x-ui",
              properties = {@ExtensionProperty(name = "x-list-visible", value = "true")}))
  private Integer sort;

  @Order(8)
  @DictionaryField(SecurityDictionaryCodes.RESOURCE_ROUTE_KIND)
  @Schema(
      title = "i18n:resources.title.routeKind",
      description = "i18n:resources.description.routeKind")
  @Column(length = 32)
  private String routeKind;

  @Order(12)
  @Schema(title = "i18n:resources.title.method", description = "i18n:resources.description.method")
  @Column(length = 16)
  private String method;

  @Order(13)
  @Schema(
      title = "i18n:resources.title.pattern",
      description = "i18n:resources.description.pattern")
  @Column(length = 240)
  private String pattern;

  @Order(20)
  @Schema(
      title = "i18n:resources.title.description",
      description = "i18n:resources.description.description")
  @Column(length = 255)
  private String description;

  @Order(14)
  @Schema(
      title = "i18n:resources.title.publicAccess",
      description = "i18n:resources.description.publicAccess")
  @Column(nullable = false)
  private Boolean publicAccess;

  @Order(15)
  @Schema(
      title = "i18n:resources.title.requireOrgTenant",
      description = "i18n:resources.description.requireOrgTenant")
  @Column(nullable = false)
  private Boolean requireOrgTenant;

  @Order(16)
  @Schema(
      title = "i18n:resources.title.grantable",
      description = "i18n:resources.description.grantable")
  @Column(nullable = false)
  private Boolean grantable;

  @Order(17)
  @Schema(
      title = "i18n:resources.title.disabled",
      description = "i18n:resources.description.disabled")
  @Column(nullable = false)
  private Boolean disabled;

  @Order(18)
  @Schema(title = "i18n:resources.title.danger", description = "i18n:resources.description.danger")
  private Boolean danger;

  @Transient
  @Schema(hidden = true)
  private Boolean checked;

  @Transient
  @Schema(hidden = true)
  private Boolean partial;

  @Override
  public void prePersist() {
    if ((code == null || code.isBlank()) && path != null && !path.isBlank()) {
      code = path.toLowerCase().replace("/", ".");
    }
    if ((name == null || name.isBlank())) {
      if (label != null && !label.isBlank()) {
        name = label;
      } else if (title != null && !title.isBlank()) {
        name = title;
      } else {
        name = code;
      }
    }
    if (type == null) {
      type = ResourceType.ACTION;
    }
    if (scopeTypes == null || scopeTypes.isEmpty()) {
      scopeTypes = EnumSet.of(ResourceScopeType.SYSTEM);
    } else {
      scopeTypes = EnumSet.copyOf(scopeTypes);
    }
    if (publicAccess == null) {
      publicAccess = false;
    }
    if (requireOrgTenant == null) {
      requireOrgTenant =
          scopeTypes.contains(ResourceScopeType.TENANT)
              && !scopeTypes.contains(ResourceScopeType.PERSONAL);
    }
    if (grantable == null) {
      grantable = type != ResourceType.GROUP && type != ResourceType.MODULE;
    }
    if (disabled == null) {
      disabled = false;
    }
    if (permissionPolicyMode == null) {
      permissionPolicyMode = PermissionPolicyMode.STANDARD;
    }
    if (permissionPolicyMode == PermissionPolicyMode.ACCESS_ONLY) {
      permissionMetadata = null;
    }
    super.prePersist();
  }
}
