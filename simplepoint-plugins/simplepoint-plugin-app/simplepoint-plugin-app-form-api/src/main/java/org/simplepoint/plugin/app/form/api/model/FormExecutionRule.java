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
  }

  /** Configuration for creating a receipt record in a target published form. */
  public record Receipt(
      String targetPageId,
      String targetFormId,
      int targetFormVersion,
      String sourceRecordField,
      Map<String, String> fields,
      String sourceDetailId,
      String targetDetailId,
      String sourceRowField,
      Map<String, String> detailFields) {
    /** Normalizes field and detail-field mapping maps into immutable copies. */
    public Receipt {
      fields = fields == null ? Map.of() : Map.copyOf(fields);
      detailFields = detailFields == null ? Map.of() : Map.copyOf(detailFields);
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
          Integer scale) {
    /** Projects a form field definition with its resolved write and masking flags. */
    public static Field from(FormFieldDefinition field, boolean writable, boolean masked) {
      return new Field(
          field.fieldId(),
          field.label(),
          field.type(),
          field.labelLocalization(),
          writable,
          masked,
          field.length(),
          field.precision(),
          field.scale());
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

  /** Published page metadata and available targets used when authoring execution rules. */
  public record Page(
      String formId,
      int formVersion,
      List<Field> fields,
      List<Field> references,
      List<Detail> details,
      List<Action> actions,
      List<String> externalClients,
      WritebackCatalog writeback) {}

  /** Result of a dry-run rule evaluation showing matched state and projected input. */
  public record Preview(Action action, boolean matched, Map<String, Object> input) {}
}
