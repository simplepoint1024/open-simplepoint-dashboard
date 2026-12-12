package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionChangeSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionOperation;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionRoleBinding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionRoleSource;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionUserMode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.component.IdentityComponentsContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;

class FormPermissionChangeExecutorTest {

  private final ObjectMapper json = new ObjectMapper();

  @Test
  void permissionChangeStepValidatesAndRoundTripsJsonCleanly() throws Exception {
    var posTarget =
        new RelatedTarget("rel-pos", "position_id", "app-hr", "page-pos", "form-pos", 1);
    var oldPosTarget =
        new RelatedTarget("rel-old-pos", "old_position_id", "app-hr", "page-pos", "form-pos", 1);

    var onboardSpec =
        new PermissionChangeSpec(
            null,
            PermissionOperation.GRANT_ROLES,
            PermissionUserMode.USER_FIELD,
            "employee_user_id",
            null,
            true,
            "dept_id",
            new PermissionRoleBinding(
                PermissionRoleSource.RELATED_FORM_ROLE_FIELD, null, posTarget, "role_ids", null),
            null);
    var transferSpec =
        new PermissionChangeSpec(
            null,
            PermissionOperation.REPLACE_ROLES,
            PermissionUserMode.USER_FIELD,
            "employee_user_id",
            null,
            false,
            "new_dept_id",
            new PermissionRoleBinding(
                PermissionRoleSource.RELATED_FORM_ROLE_FIELD, null, posTarget, "role_ids", null),
            new PermissionRoleBinding(
                PermissionRoleSource.RELATED_FORM_ROLE_FIELD, null, oldPosTarget, "role_ids", null));
    var offboardSpec =
        new PermissionChangeSpec(
            null,
            PermissionOperation.OFFBOARD_TENANT_MEMBER,
            PermissionUserMode.USER_FIELD,
            "employee_user_id",
            null,
            false,
            null,
            null,
            null);

    var plan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "step-onboard",
                    "入职自动拉入租户并按岗位授角",
                    new Trigger(TriggerKind.APPROVED, null),
                    null,
                    null,
                    null,
                    null,
                    onboardSpec),
                new Step(
                    "step-transfer",
                    "调岗差量替换角色",
                    new Trigger(TriggerKind.STEP_SUCCEEDED, "step-onboard"),
                    null,
                    null,
                    null,
                    null,
                    transferSpec),
                new Step(
                    "step-offboard",
                    "离职退租并回收权限",
                    new Trigger(TriggerKind.STEP_SUCCEEDED, "step-transfer"),
                    null,
                    null,
                    null,
                    null,
                    offboardSpec)));

    String encoded = json.writeValueAsString(plan);
    FormExecutionPlan decoded = json.readValue(encoded, FormExecutionPlan.class);
    assertThat(decoded.steps()).hasSize(3);
    assertThat(decoded.steps().get(0).permissionChange().ensureTenantMembership()).isTrue();
    assertThat(decoded.steps().get(1).permissionChange().operation())
        .isEqualTo(PermissionOperation.REPLACE_ROLES);
    assertThat(decoded.steps().get(2).permissionChange().operation())
        .isEqualTo(PermissionOperation.OFFBOARD_TENANT_MEMBER);
  }

  @Test
  void rejectsInvalidPermissionChangeCombinations() {
    // GRANT_ROLES without grantRoles is rejected.
    assertThatThrownBy(
            () ->
                new PermissionChangeSpec(
                    null,
                    PermissionOperation.GRANT_ROLES,
                    PermissionUserMode.SUBMITTER,
                    null,
                    null,
                    true,
                    null,
                    null,
                    null))
        .isInstanceOf(IllegalArgumentException.class);

    // OFFBOARD_TENANT_MEMBER with role bindings is rejected.
    assertThatThrownBy(
            () ->
                new PermissionChangeSpec(
                    null,
                    PermissionOperation.OFFBOARD_TENANT_MEMBER,
                    PermissionUserMode.USER_FIELD,
                    "user_id",
                    null,
                    false,
                    null,
                    new PermissionRoleBinding(
                        PermissionRoleSource.STATIC_ROLES, null, null, null, List.of("role-1")),
                    null))
        .isInstanceOf(IllegalArgumentException.class);

    // REPLACE_ROLES missing revokeRoles is rejected.
    assertThatThrownBy(
            () ->
                new PermissionChangeSpec(
                    null,
                    PermissionOperation.REPLACE_ROLES,
                    PermissionUserMode.USER_FIELD,
                    "user_id",
                    null,
                    false,
                    null,
                    new PermissionRoleBinding(
                        PermissionRoleSource.DIRECT_ROLE_FIELD, "roles", null, null, null),
                    null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void extractsMultiAndSingleRoleFieldValuesDeterministically() {
    assertThat(FormComponentValues.extractRoleValues("role-1", false)).containsExactly("role-1");
    assertThat(FormComponentValues.extractRoleValues("[\"role-1\",\"role-2\",\"role-1\"]", true))
        .containsExactly("role-1", "role-2");
    assertThat(FormComponentValues.extractRoleValues("***", false)).isEmpty();
    assertThat(FormComponentValues.extractRoleValues(Map.of(), true)).isEmpty();
  }

  @Test
  void validateAcceptsJsonStoredMultiRoleField() {
    var userField =
        new FormFieldDefinition(
            "target_user",
            "target_user",
            "目标员工",
            "目标员工",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            true,
            64,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    var roleField =
        new FormFieldDefinition(
            "temp_roles",
            "temp_roles",
            "临时角色",
            "临时角色",
            FormFieldType.JSON,
            FormStorageMode.STORED,
            false,
            true,
            null,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    var root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            ApplicationFormApiVersion.RENDERER_V1,
            null,
            24,
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(
                new FormComponentDefinition(
                    "c_user",
                    IdentityComponentsContributor.USER_TYPE,
                    ApplicationFormApiVersion.RENDERER_V1,
                    "target_user",
                    12,
                    "目标员工",
                    null,
                    null,
                    null,
                    false,
                    Map.of("directory", new FormValue(FormValueKind.STRING, "tenant")),
                    List.of(),
                    null),
                new FormComponentDefinition(
                    "c_roles",
                    IdentityComponentsContributor.ROLE_TYPE,
                    ApplicationFormApiVersion.RENDERER_V1,
                    "temp_roles",
                    12,
                    "临时角色",
                    null,
                    null,
                    null,
                    false,
                    Map.of(
                        "multiple", new FormValue(FormValueKind.BOOLEAN, "true"),
                        "directory", new FormValue(FormValueKind.STRING, "tenant-ids"),
                        "excludeAdminRoles", new FormValue(FormValueKind.BOOLEAN, "true")),
                    List.of(),
                    null)),
            null);
    var document =
        new ApplicationFormDocument(
            ApplicationFormApiVersion.DOCUMENT_V1,
            List.of(userField, roleField),
            List.of(),
            List.of(
                new FormSceneDefinition(
                    "main", "main", "主表单", FormSceneType.MAIN, null, root)),
            List.of(),
            List.of(),
            List.of());
    var published =
        new PublishedApplicationForm(
            "tenant-1",
            "app-1",
            "page-1",
            "临时权限申请单",
            "form-1",
            "临时权限表单",
            1,
            "app.page.1",
            "model-1",
            1,
            "checksum-1",
            document);
    var executor =
        new FormPermissionChangeExecutor(null, null, null, null, null, null, null, null);
    var spec =
        new PermissionChangeSpec(
            null,
            PermissionOperation.GRANT_ROLES,
            PermissionUserMode.USER_FIELD,
            "target_user",
            null,
            false,
            null,
            new PermissionRoleBinding(
                PermissionRoleSource.DIRECT_ROLE_FIELD, "temp_roles", null, null, null),
            null);
    executor.validate(published, spec, Map.of());
  }
}
