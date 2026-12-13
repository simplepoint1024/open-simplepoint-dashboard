package org.simplepoint.plugin.app.form.api.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Workbench contract for an approval-triggered action on an exact published binding. */
public final class FormExecutionRule {
  private FormExecutionRule() {}

  /** Action kind executed when an approval rule triggers. */
  public enum Action {
    NONE,
    CREATE_RECEIPT,
    REQUEST_EXTERNAL_RESULT
  }

  /** Reserved workflow definition identifier for non-approval record-triggered execution rules. */
  public static final String RECORD_LIFECYCLE_DEFINITION_ID = "sp.record.lifecycle";

  /** Reserved workflow definition version for non-approval record-triggered execution rules. */
  public static final int RECORD_LIFECYCLE_DEFINITION_VERSION = 1;

  /** Published form version and workflow definition version bound to an execution rule. */
  public record Binding(int formVersion, String definitionId, int definitionVersion) {
    /** Validates form version, definition identifier, and definition version. */
    public Binding {
      if (formVersion < 1
          || definitionVersion < 1
          || definitionId == null
          || !definitionId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
        throw new IllegalArgumentException("Invalid execution rule binding");
      }
    }

    /** Creates the binding for non-approval record-triggered automation on one form version. */
    public static Binding recordLifecycle(int formVersion) {
      return new Binding(
          formVersion, RECORD_LIFECYCLE_DEFINITION_ID, RECORD_LIFECYCLE_DEFINITION_VERSION);
    }

    /** Returns whether this binding targets record lifecycle events instead of a workflow. */
    public boolean recordLifecycle() {
      return RECORD_LIFECYCLE_DEFINITION_ID.equals(definitionId)
          && definitionVersion == RECORD_LIFECYCLE_DEFINITION_VERSION;
    }
  }

  /** Configuration for creating a receipt record in a target published form. */
  public record Receipt(
      String targetPageId,
      String targetFormId,
      int targetFormVersion,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String sourceRecordField,
      Map<String, String> fields,
      String sourceDetailId,
      String targetDetailId,
      String sourceRowField,
      Map<String, String> detailFields,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          FormRecordState targetState,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          Map<String, FormValue> constants,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String targetApplicationId) {
    /** Creates a legacy draft receipt mapping with an explicit source record identity field. */
    public Receipt(
        String targetPageId,
        String targetFormId,
        int targetFormVersion,
        String sourceRecordField,
        Map<String, String> fields,
        String sourceDetailId,
        String targetDetailId,
        String sourceRowField,
        Map<String, String> detailFields) {
      this(
          targetPageId,
          targetFormId,
          targetFormVersion,
          sourceRecordField,
          fields,
          sourceDetailId,
          targetDetailId,
          sourceRowField,
          detailFields,
          null,
          Map.of(),
          null);
    }

    /** Creates a same-application receipt mapping with optional target state and constants. */
    public Receipt(
        String targetPageId,
        String targetFormId,
        int targetFormVersion,
        String sourceRecordField,
        Map<String, String> fields,
        String sourceDetailId,
        String targetDetailId,
        String sourceRowField,
        Map<String, String> detailFields,
        FormRecordState targetState,
        Map<String, FormValue> constants) {
      this(
          targetPageId,
          targetFormId,
          targetFormVersion,
          sourceRecordField,
          fields,
          sourceDetailId,
          targetDetailId,
          sourceRowField,
          detailFields,
          targetState,
          constants,
          null);
    }

    /** Normalizes field, detail-field, constant maps, and optional target application ID. */
    public Receipt {
      fields = fields == null ? Map.of() : Map.copyOf(fields);
      detailFields = detailFields == null ? Map.of() : Map.copyOf(detailFields);
      constants = constants == null ? Map.of() : Map.copyOf(constants);
      targetApplicationId =
          targetApplicationId == null || targetApplicationId.isBlank()
              ? null
              : targetApplicationId.trim();
    }

    /** Returns the effective target application ID, defaulting to the source application. */
    public String effectiveTargetApplicationId(String sourceApplicationId) {
      return targetApplicationId == null ? sourceApplicationId : targetApplicationId;
    }

    /** Returns the effective initial state for the created target record, defaulting to DRAFT. */
    public FormRecordState effectiveTargetState() {
      return targetState == null ? FormRecordState.DRAFT : targetState;
    }
  }

  /** Configuration referencing a registered external service client. */
  public record External(String clientId) {
    /** Validates the external client identifier format. */
    public External {
      if (clientId == null || !clientId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
        throw new IllegalArgumentException("The external action requires a registered client");
      }
    }
  }

  /** Specification describing either a single approval action or a multi-step execution plan. */
  public record Spec(
      Action action,
      FormCondition condition,
      Receipt receipt,
      External external,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          FormExecutionPlan plan) {
    /** Creates a specification backed by a multi-step execution plan. */
    public static Spec plan(FormExecutionPlan automation) {
      return new Spec(Action.NONE, null, null, null, java.util.Objects.requireNonNull(automation));
    }

    /** Creates a single-action specification without an execution plan. */
    public Spec(Action action, FormCondition condition, Receipt receipt, External external) {
      this(action, condition, receipt, external, null);
    }

    /** Validates mutual consistency between action kind, configuration, and execution plan. */
    public Spec {
      if (action == null
          || (action == Action.CREATE_RECEIPT) != (receipt != null)
          || (action == Action.REQUEST_EXTERNAL_RESULT) != (external != null)
          || action == Action.NONE && condition != null
          || plan != null && action != Action.NONE) {
        throw new IllegalArgumentException(
            "Execution rule must describe an action or an execution plan");
      }
    }
  }

  /** Command to save a draft execution rule specification for a binding. */
  public record Save(Binding binding, long expectedRevision, Spec spec) {}

  /** Command to publish the current draft execution rule for a binding. */
  public record Publish(Binding binding, long expectedRevision) {}

  /** Synthetic main and detail values supplied to evaluate a dry-run rule preview. */
  public record Sample(
      Map<String, Object> values, Map<String, List<Map<String, Object>>> details) {}

  /** Command to preview execution rule evaluation against a submission or sample payload. */
  public record DryRun(
      Binding binding,
      Spec spec,
      String submissionId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Sample sample) {
    /** Creates a dry-run request targeting an existing submission without sample overrides. */
    public DryRun(Binding binding, Spec spec, String submissionId) {
      this(binding, spec, submissionId, null);
    }
  }

  /** Immutable published execution rule version snapshot. */
  public record Version(int version, Spec spec, Instant publishedAt) {}

  /** Authoring workspace containing the current draft and published rule versions. */
  public record Workspace(long draftRevision, Spec draft, List<Version> versions) {}

  /** Authorized form field descriptor exposed to rule editors. */
  public record Field(
      String id,
      String label,
      FormFieldType type,
      org.simplepoint.api.locale.LocalizedText labelLocalization,
      boolean writable,
      boolean masked,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Integer length,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Integer precision,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Integer scale,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String referenceTargetFormId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String componentType) {
    /** Creates a scalar field descriptor without reference target or component metadata. */
    public Field(
        String id,
        String label,
        FormFieldType type,
        org.simplepoint.api.locale.LocalizedText labelLocalization,
        boolean writable,
        boolean masked,
        Integer length,
        Integer precision,
        Integer scale) {
      this(
          id,
          label,
          type,
          labelLocalization,
          writable,
          masked,
          length,
          precision,
          scale,
          null,
          null);
    }

    /** Creates a field descriptor without explicit component type metadata. */
    public Field(
        String id,
        String label,
        FormFieldType type,
        org.simplepoint.api.locale.LocalizedText labelLocalization,
        boolean writable,
        boolean masked,
        Integer length,
        Integer precision,
        Integer scale,
        String referenceTargetFormId) {
      this(
          id,
          label,
          type,
          labelLocalization,
          writable,
          masked,
          length,
          precision,
          scale,
          referenceTargetFormId,
          null);
    }

    /** Projects a form field definition with its resolved write and masking flags. */
    public static Field from(FormFieldDefinition field, boolean writable, boolean masked) {
      return fromReference(field, writable, masked, null, null);
    }

    /** Projects a form field definition with component type metadata. */
    public static Field from(
        FormFieldDefinition field, boolean writable, boolean masked, String componentType) {
      return fromReference(field, writable, masked, null, componentType);
    }

    /** Projects a form field definition with optional target form identity for references. */
    public static Field fromReference(
        FormFieldDefinition field,
        boolean writable,
        boolean masked,
        String referenceTargetFormId) {
      return fromReference(field, writable, masked, referenceTargetFormId, null);
    }

    /** Projects a form field definition with reference target and component metadata. */
    public static Field fromReference(
        FormFieldDefinition field,
        boolean writable,
        boolean masked,
        String referenceTargetFormId,
        String componentType) {
      return new Field(
          field.fieldId(),
          field.label(),
          field.type(),
          field.labelLocalization(),
          writable,
          masked,
          field.length(),
          field.precision(),
          field.scale(),
          referenceTargetFormId,
          componentType);
    }
  }

  /** Detail table descriptor exposed to rule editors. */
  public record Detail(
      String id,
      String label,
      org.simplepoint.api.locale.LocalizedText labelLocalization,
      List<Field> fields) {}

  /** Authorized catalog of fields, detail tables, and capabilities for a published page. */
  public record FieldCatalog(
      List<Field> fields, List<Detail> details, boolean canCreate, boolean canStartProcess) {}

  /** Field descriptor enriched with choices and storage mode for writeback authoring. */
  public record WritebackField(
      Field field, List<FormChoiceOption> choices, FormStorageMode storageMode) {}

  /** Detail table descriptor enriched with writeback field metadata. */
  public record WritebackDetail(
      String id,
      String label,
      org.simplepoint.api.locale.LocalizedText labelLocalization,
      List<WritebackField> fields) {}

  /** Catalog of main and detail fields eligible for writeback configuration. */
  public record WritebackCatalog(List<WritebackField> fields, List<WritebackDetail> details) {}

  /**
   * Authorized related target page and writable catalog reachable through a root or detail
   * reference.
   */
  public record RelatedWritebackTarget(
      String relationId,
      String sourceFieldId,
      String sourceFieldLabel,
      org.simplepoint.api.locale.LocalizedText sourceFieldLabelLocalization,
      String targetApplicationId,
      String targetPageId,
      String targetPageName,
      String targetFormId,
      int targetFormVersion,
      WritebackCatalog writeback,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String sourceDetailId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String sourceDetailLabel,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          org.simplepoint.api.locale.LocalizedText sourceDetailLabelLocalization) {
    /** Creates a root-reference related writeback target descriptor without detail metadata. */
    public RelatedWritebackTarget(
        String relationId,
        String sourceFieldId,
        String sourceFieldLabel,
        org.simplepoint.api.locale.LocalizedText sourceFieldLabelLocalization,
        String targetApplicationId,
        String targetPageId,
        String targetPageName,
        String targetFormId,
        int targetFormVersion,
        WritebackCatalog writeback) {
      this(
          relationId,
          sourceFieldId,
          sourceFieldLabel,
          sourceFieldLabelLocalization,
          targetApplicationId,
          targetPageId,
          targetPageName,
          targetFormId,
          targetFormVersion,
          writeback,
          null,
          null,
          null);
    }
  }

  /** Authorized related target page exposing readable role fields through a root reference. */
  public record RelatedRoleTarget(
      String relationId,
      String sourceFieldId,
      String sourceFieldLabel,
      org.simplepoint.api.locale.LocalizedText sourceFieldLabelLocalization,
      String targetApplicationId,
      String targetPageId,
      String targetPageName,
      String targetFormId,
      int targetFormVersion,
      List<Field> roleFields) {
    /** Copies role field descriptors into an immutable list. */
    public RelatedRoleTarget {
      roleFields = roleFields == null ? List.of() : List.copyOf(roleFields);
    }
  }

  /** Published page metadata and available targets used when authoring execution rules. */
  public record Page(
      String formId,
      int formVersion,
      List<Field> fields,
      List<Field> references,
      List<Detail> details,
      List<Action> actions,
      List<String> externalClients,
      WritebackCatalog writeback,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          List<RelatedWritebackTarget> relatedWritebacks,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          List<Field> roleFields,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          List<RelatedRoleTarget> relatedRoleTargets,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          List<Field> scheduleRuleFields) {
    /** Creates page metadata without cross-form related targets. */
    public Page(
        String formId,
        int formVersion,
        List<Field> fields,
        List<Field> references,
        List<Detail> details,
        List<Action> actions,
        List<String> externalClients,
        WritebackCatalog writeback) {
      this(
          formId,
          formVersion,
          fields,
          references,
          details,
          actions,
          externalClients,
          writeback,
          List.of(),
          List.of(),
          List.of(),
          List.of());
    }

    /** Creates page metadata without role or schedule automation targets. */
    public Page(
        String formId,
        int formVersion,
        List<Field> fields,
        List<Field> references,
        List<Detail> details,
        List<Action> actions,
        List<String> externalClients,
        WritebackCatalog writeback,
        List<RelatedWritebackTarget> relatedWritebacks) {
      this(
          formId,
          formVersion,
          fields,
          references,
          details,
          actions,
          externalClients,
          writeback,
          relatedWritebacks,
          List.of(),
          List.of(),
          List.of());
    }

    /** Creates page metadata without schedule rule field descriptors. */
    public Page(
        String formId,
        int formVersion,
        List<Field> fields,
        List<Field> references,
        List<Detail> details,
        List<Action> actions,
        List<String> externalClients,
        WritebackCatalog writeback,
        List<RelatedWritebackTarget> relatedWritebacks,
        List<Field> roleFields,
        List<RelatedRoleTarget> relatedRoleTargets) {
      this(
          formId,
          formVersion,
          fields,
          references,
          details,
          actions,
          externalClients,
          writeback,
          relatedWritebacks,
          roleFields,
          relatedRoleTargets,
          List.of());
    }

    /** Normalizes optional related, role, and schedule targets into immutable lists. */
    public Page {
      relatedWritebacks =
          relatedWritebacks == null ? List.of() : List.copyOf(relatedWritebacks);
      roleFields = roleFields == null ? List.of() : List.copyOf(roleFields);
      relatedRoleTargets =
          relatedRoleTargets == null ? List.of() : List.copyOf(relatedRoleTargets);
      scheduleRuleFields =
          scheduleRuleFields == null ? List.of() : List.copyOf(scheduleRuleFields);
    }
  }

  /** Result of a dry-run rule evaluation showing matched state and projected input. */
  public record Preview(Action action, boolean matched, Map<String, Object> input) {}
}
