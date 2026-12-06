package org.simplepoint.plugin.app.form.api.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Workbench contract for an approval-triggered action on an exact published binding. */
public final class FormExecutionRule {
  private FormExecutionRule() {}

  public enum Action { NONE, CREATE_RECEIPT, REQUEST_EXTERNAL_RESULT }

  public record Binding(int formVersion, String definitionId, int definitionVersion) {
    public Binding {
      if (formVersion < 1 || definitionVersion < 1 || definitionId == null
          || !definitionId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
        throw new IllegalArgumentException("Invalid execution rule binding");
      }
    }
  }

  public record Receipt(String targetPageId, String targetFormId, int targetFormVersion,
      String sourceRecordField, Map<String, String> fields, String sourceDetailId,
      String targetDetailId, String sourceRowField, Map<String, String> detailFields) {
    public Receipt {
      fields = fields == null ? Map.of() : Map.copyOf(fields);
      detailFields = detailFields == null ? Map.of() : Map.copyOf(detailFields);
    }
  }

  public record External(String clientId) {
    public External {
      if (clientId == null || !clientId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
        throw new IllegalArgumentException("The external action requires a registered client");
      }
    }
  }

  public record Spec(Action action, FormCondition condition, Receipt receipt, External external,
      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
      FormExecutionPlan plan) {
    public static Spec plan(FormExecutionPlan automation) {
      return new Spec(Action.NONE, null, null, null, java.util.Objects.requireNonNull(automation));
    }

    public Spec(Action action, FormCondition condition, Receipt receipt, External external) {
      this(action, condition, receipt, external, null);
    }

    public Spec {
      if (action == null || (action == Action.CREATE_RECEIPT) != (receipt != null)
          || (action == Action.REQUEST_EXTERNAL_RESULT) != (external != null)
          || action == Action.NONE && condition != null || plan != null && action != Action.NONE) {
        throw new IllegalArgumentException("Execution rule must describe an action or an execution plan");
      }
    }
  }

  public record Save(Binding binding, long expectedRevision, Spec spec) {}
  public record Publish(Binding binding, long expectedRevision) {}
  public record Sample(Map<String, Object> values, Map<String, List<Map<String, Object>>> details) {}

  public record DryRun(Binding binding, Spec spec, String submissionId,
      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
      Sample sample) {
    public DryRun(Binding binding, Spec spec, String submissionId) {
      this(binding, spec, submissionId, null);
    }
  }

  public record Version(int version, Spec spec, Instant publishedAt) {}
  public record Workspace(long draftRevision, Spec draft, List<Version> versions) {}

  public record Field(String id, String label, FormFieldType type,
      org.simplepoint.api.locale.LocalizedText labelLocalization, boolean writable, boolean masked,
      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
      Integer length,
      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
      Integer precision,
      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
      Integer scale) {
    public static Field from(FormFieldDefinition field, boolean writable, boolean masked) {
      return new Field(field.fieldId(), field.label(), field.type(), field.labelLocalization(), writable, masked,
          field.length(), field.precision(), field.scale());
    }
  }
  public record Detail(String id, String label,
      org.simplepoint.api.locale.LocalizedText labelLocalization, List<Field> fields) {}
  public record FieldCatalog(List<Field> fields, List<Detail> details, boolean canCreate, boolean canStartProcess) {}
  public record WritebackField(Field field, List<FormChoiceOption> choices, FormStorageMode storageMode) {}
  public record WritebackDetail(String id, String label,
      org.simplepoint.api.locale.LocalizedText labelLocalization, List<WritebackField> fields) {}
  public record WritebackCatalog(List<WritebackField> fields, List<WritebackDetail> details) {}
  public record Page(String formId, int formVersion, List<Field> fields, List<Field> references, List<Detail> details,
      List<Action> actions, List<String> externalClients, WritebackCatalog writeback) {}

  public record Preview(Action action, boolean matched, Map<String, Object> input) {}
}
