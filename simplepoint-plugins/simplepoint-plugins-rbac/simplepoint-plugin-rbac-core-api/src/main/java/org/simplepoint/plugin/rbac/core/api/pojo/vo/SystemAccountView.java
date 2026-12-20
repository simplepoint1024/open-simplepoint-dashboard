package org.simplepoint.plugin.rbac.core.api.pojo.vo;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.annotation.PermissionFields;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.security.SecurityDictionaryCodes;
import org.simplepoint.security.entity.SystemIdentity;
import org.simplepoint.security.entity.SystemRole;
import org.simplepoint.security.entity.User;
import org.springframework.core.annotation.Order;

/** Read model and UI contract for the SYSTEM workspace identity control plane. */
@Schema(title = "i18n:system-accounts.account", description = "i18n:system-accounts.boundary")
@ButtonDeclarations({
  @ButtonDeclaration(
      title = "i18n:system-accounts.assign",
      key = "config.system-identity",
      color = "danger",
      icon = Icons.SAFETY_OUTLINED,
      sort = 0,
      argumentMinSize = 1,
      argumentMaxSize = 1,
      danger = true,
      authority = "system.identity.manage")
})
@org.simplepoint.core.query.TableQuery(
    value = {
      @org.simplepoint.core.query.QueryField("name"),
      @org.simplepoint.core.query.QueryField("email"),
      @org.simplepoint.core.query.QueryField("enabled"),
      @org.simplepoint.core.query.QueryField("superAdmin"),
      @org.simplepoint.core.query.QueryField("revision"),
      @org.simplepoint.core.query.QueryField("id")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public record SystemAccountView(
    @PermissionFields(resource = User.class, value = "id")
        @Order(0)
        @Schema(
            title = "i18n:platform-accounts.id",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String id,
    @PermissionFields(resource = User.class, value = "name")
        @Order(1)
        @Schema(
            title = "i18n:platform-accounts.name",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String name,
    @PermissionFields(resource = User.class, value = "email")
        @Order(2)
        @Schema(
            title = "i18n:platform-accounts.email",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String email,
    @PermissionFields(resource = User.class, value = "enabled")
        @Order(3)
        @Schema(
            title = "i18n:platform-accounts.enabled",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        boolean enabled,
    @PermissionFields(resource = User.class, value = "superAdmin")
        @Order(4)
        @Schema(
            title = "i18n:platform-accounts.root",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        boolean superAdmin,
    @PermissionFields(resource = SystemIdentity.class, value = "roles")
        @Order(5)
        @DictionaryField(SecurityDictionaryCodes.SYSTEM_ROLE)
        @Schema(
            title = "i18n:system-accounts.identity",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        Set<SystemRole> roles,
    @PermissionFields(resource = User.class, value = "authorizationVersion")
        @Order(6)
        @Schema(
            title = "i18n:platform-accounts.revision",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        long revision) {
  /** Projects fields through the same source-field policies as the query schema. */
  public Map<String, Object> project() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("id", id);
    values.put("name", name);
    values.put("email", email);
    values.put("enabled", enabled);
    values.put("superAdmin", superAdmin);
    values.put("roles", roles);
    values.put("revision", revision);
    return FieldPermissionPolicy.project(SystemAccountView.class, values);
  }
}
