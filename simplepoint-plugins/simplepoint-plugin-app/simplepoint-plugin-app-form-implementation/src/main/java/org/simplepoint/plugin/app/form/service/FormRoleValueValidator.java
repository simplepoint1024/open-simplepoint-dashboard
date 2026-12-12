package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.component.IdentityComponentsContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.rbac.core.api.service.IdentityPermissionAutomationPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Validates {@code field.role} values against live tenant roles and admin guardrails on write. */
@Component
class FormRoleValueValidator {

  private final @Nullable IdentityPermissionAutomationPort permissionAutomation;

  @Autowired
  FormRoleValueValidator(
      @Autowired(required = false) @Nullable
          final IdentityPermissionAutomationPort permissionAutomation) {
    this.permissionAutomation = permissionAutomation;
  }

  void validate(final PublishedApplicationForm form, final Map<String, Object> values) {
    if (form == null || values == null || values.isEmpty()) {
      return;
    }
    Map<String, RoleFieldSpec> roleFields = collectTenantRoleIdFields(form.document());
    if (roleFields.isEmpty()) {
      return;
    }
    for (var entry : roleFields.entrySet()) {
      String fieldId = entry.getKey();
      if (!values.containsKey(fieldId)) {
        continue;
      }
      Object raw = values.get(fieldId);
      if (raw == null || "".equals(raw)) {
        continue;
      }
      RoleFieldSpec spec = entry.getValue();
      List<String> roleIds = FormComponentValues.extractRoleValues(raw, spec.multiple());
      if (roleIds.isEmpty()) {
        continue;
      }
      if (permissionAutomation == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Role validation service is currently unavailable");
      }
      var result =
          permissionAutomation.validateRoles(
              form.tenantId(), roleIds, !spec.excludeAdminRoles());
      if (!result.valid()) {
        if (!result.blockedAdminRoleIds().isEmpty()) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_INVALID,
              "Field cannot select protected admin roles: " + fieldId);
        }
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_INVALID,
            "Field contains invalid or foreign-tenant role IDs: " + fieldId);
      }
    }
  }

  static Map<String, RoleFieldSpec> collectTenantRoleIdFields(
      final ApplicationFormDocument document) {
    if (document == null || document.scenes() == null) {
      return Map.of();
    }
    Map<String, RoleFieldSpec> fields = new LinkedHashMap<>();
    for (var scene : document.scenes()) {
      visit(scene.root(), fields);
    }
    return fields;
  }

  private static void visit(
      final FormComponentDefinition component, final Map<String, RoleFieldSpec> fields) {
    if (component == null) {
      return;
    }
    if (IdentityComponentsContributor.ROLE_TYPE.equals(component.componentType())
        && component.fieldId() != null
        && IdentityComponentsContributor.DIR_ROLE_IDS.equals(
            IdentityComponentsContributor.roleDirectory(component))) {
      fields.putIfAbsent(
          component.fieldId(),
          new RoleFieldSpec(
              IdentityComponentsContributor.roleMultiple(component),
              IdentityComponentsContributor.roleExcludeAdmin(component)));
    }
    if (component.children() != null) {
      for (var child : component.children()) {
        visit(child, fields);
      }
    }
  }

  record RoleFieldSpec(boolean multiple, boolean excludeAdminRoles) {}
}
