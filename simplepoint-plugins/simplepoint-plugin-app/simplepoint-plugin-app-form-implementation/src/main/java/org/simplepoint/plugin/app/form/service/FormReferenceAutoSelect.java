package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceContextFilter;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceSearchContext;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RecordCurrentTargetsQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSchemaReference;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Authoritatively resolves unique {@code autoSelectSingle} business references during record
 * creation using the caller's live permissions and server-bound context filters.
 */
@Component
final class FormReferenceAutoSelect {
  private static final String ORGANIZATION_ATTRIBUTE = "X-Org-Dept-Id";

  private final FormRelationTargetResolver relations;
  private final DnaInvocationContextFactory contexts;
  private final DnaFormRuntimeService dna;
  private final FormRecordReadAuthority readAuthority;

  FormReferenceAutoSelect(
      final FormRelationTargetResolver relations,
      final DnaInvocationContextFactory contexts,
      final DnaFormRuntimeService dna,
      final FormRecordReadAuthority readAuthority) {
    this.relations = relations;
    this.contexts = contexts;
    this.dna = dna;
    this.readAuthority = readAuthority;
  }

  /** Returns whether the declared field is backed by an active unique auto-select reference. */
  static boolean isAutoSelectSingleField(
      final ApplicationFormDocument document, final String detailId, final String fieldId) {
    if (document == null || fieldId == null) {
      return false;
    }
    return document.relations().stream()
        .anyMatch(
            relation ->
                !relation.retired()
                    && relation.sourceField() != null
                    && Objects.equals(detailId, relation.sourceField().detailId())
                    && fieldId.equals(relation.sourceField().fieldId())
                    && relation.referenceView() != null
                    && Boolean.TRUE.equals(relation.referenceView().autoSelectSingle()));
  }

  /** Returns whether all context filters are server-bound (no client FORM/ROW inputs). */
  static boolean hasServerContextOnly(final FormRelationDefinition relation) {
    if (relation == null || relation.referenceView() == null) {
      return false;
    }
    for (var filter : relation.referenceView().contextFilters()) {
      if (filter.source() != FormReferenceContextFilter.Source.CURRENT_USER
          && filter.source() != FormReferenceContextFilter.Source.ORGANIZATION) {
        return false;
      }
    }
    return true;
  }

  /**
   * Resolves the authoritative unique target record ID for a server-context-only {@code
   * autoSelectSingle} parent relation during record creation.
   */
  String resolveUniqueCandidateForCreate(
      final PublishedApplicationForm source, final FormRelationDefinition relation) {
    if (source == null
        || relation == null
        || relation.retired()
        || relation.sourceField() == null
        || relation.sourceField().detailId() != null
        || relation.referenceView() == null
        || !Boolean.TRUE.equals(relation.referenceView().autoSelectSingle())
        || !hasServerContextOnly(relation)) {
      return null;
    }
    Map<String, FormFieldDefinition> fieldsById = new LinkedHashMap<>();
    source.document().fields().forEach(field -> fieldsById.put(field.fieldId(), field));
    FormFieldDefinition field = fieldsById.get(relation.sourceField().fieldId());
    DnaInvocationContext sourceContext = contexts.forForm(source);
    if (field == null
        || field.storageMode() != FormStorageMode.REFERENCE
        || !readable(source.physicalModelId(), field, sourceContext)) {
      return null;
    }
    AuthorizationContext auth = AuthorizationContextHolder.getContext();
    String actorId =
        sourceContext != null && sourceContext.actorId() != null
            ? sourceContext.actorId()
            : auth == null ? null : auth.getUserId();
    String orgId =
        sourceContext != null && sourceContext.organizationId() != null
            ? sourceContext.organizationId()
            : auth == null ? null : auth.getAttribute(ORGANIZATION_ATTRIBUTE);
    return resolveUniqueCandidateId(
        source, relation, fieldsById, Map.of(), sourceContext, orgId, actorId);
  }

  /**
   * Resolves omitted or blank parent references configured with {@code autoSelectSingle}.
   *
   * <p>Read-only fields ({@code !allowsWrite(null)}) reject client-supplied non-blank values by
   * refusing to mark them server-filled; only server-resolved unique candidates are marked
   * server-filled. Editable fields respect explicit client selections or explicit {@code null}
   * clears.
   */
  FormDynamicDefaults.FillResult resolveForCreate(
      final PublishedApplicationForm form,
      final Map<String, Object> rawClientValues,
      final FormDynamicDefaults.FillResult dynamicFill,
      final DnaInvocationContext writeContext,
      final boolean trustedAcceptedSnapshot) {
    if (form == null) {
      return dynamicFill;
    }
    List<FormRelationDefinition> candidates =
        form.document().relations().stream()
            .filter(
                relation ->
                    !relation.retired()
                        && relation.sourceField() != null
                        && relation.sourceField().detailId() == null
                        && relation.referenceView() != null
                        && Boolean.TRUE.equals(relation.referenceView().autoSelectSingle()))
            .toList();
    if (candidates.isEmpty()) {
      return dynamicFill;
    }

    Map<String, FormFieldDefinition> fieldsById = new LinkedHashMap<>();
    form.document().fields().forEach(field -> fieldsById.put(field.fieldId(), field));

    Map<String, Object> working =
        dynamicFill.values() == null
            ? new LinkedHashMap<>()
            : new LinkedHashMap<>(dynamicFill.values());
    Set<String> serverFilled = new LinkedHashSet<>(dynamicFill.serverFilled());

    AuthorizationContext auth = AuthorizationContextHolder.getContext();
    String actorId =
        writeContext != null && writeContext.actorId() != null
            ? writeContext.actorId()
            : auth == null ? null : auth.getUserId();
    String orgId =
        writeContext != null && writeContext.organizationId() != null
            ? writeContext.organizationId()
            : auth == null ? null : auth.getAttribute(ORGANIZATION_ATTRIBUTE);
    DnaInvocationContext sourceContext = contexts.forForm(form);

    for (FormRelationDefinition relation : candidates) {
      String fieldId = relation.sourceField().fieldId();
      FormFieldDefinition field = fieldsById.get(fieldId);
      if (field == null || field.storageMode() != FormStorageMode.REFERENCE) {
        continue;
      }
      boolean writable = field.allowsWrite(null);
      boolean clientSuppliedKey = rawClientValues != null && rawClientValues.containsKey(fieldId);
      Object rawClientVal = rawClientValues == null ? null : rawClientValues.get(fieldId);
      boolean clientHasValue =
          rawClientVal != null && (!(rawClientVal instanceof String text) || !text.isBlank());

      if (clientHasValue) {
        if (!writable && trustedAcceptedSnapshot) {
          serverFilled.add(fieldId);
        }
        // Editable explicit values are kept; read-only spoofed client values stay unmarked so
        // FormRecordPayloadCompiler rejects them.
        continue;
      }
      if (writable && clientSuppliedKey && rawClientVal == null) {
        // Respect explicit null clear on an optional writable reference.
        continue;
      }
      if (!readable(form.physicalModelId(), field, sourceContext)) {
        continue;
      }

      String uniqueId =
          resolveUniqueCandidateId(
              form, relation, fieldsById, working, sourceContext, orgId, actorId);
      if (uniqueId != null) {
        working.put(fieldId, uniqueId);
        if (!writable) {
          serverFilled.add(fieldId);
        }
      } else if (!writable && working.containsKey(fieldId)) {
        working.remove(fieldId);
      }
    }
    return new FormDynamicDefaults.FillResult(working, serverFilled);
  }

  private String resolveUniqueCandidateId(
      final PublishedApplicationForm source,
      final FormRelationDefinition relation,
      final Map<String, FormFieldDefinition> sourceFields,
      final Map<String, Object> workingValues,
      final DnaInvocationContext sourceContext,
      final String organizationId,
      final String actorId) {
    try {
      var target = relations.resolve(source, relation.relationId()).target();
      var view = relation.referenceView();
      var targetFields = FormReferenceViewPolicy.validate(view, target.document());
      var targetContext = contexts.forRelatedRead(source, target);
      if (targetContext == null
          || !readable(target.physicalModelId(), targetFields.get(view.labelFieldId()), targetContext)) {
        return null;
      }
      for (var filter : view.contextFilters()) {
        if (!readable(
            target.physicalModelId(), targetFields.get(filter.targetFieldId()), targetContext)) {
          return null;
        }
      }
      FormReferenceSearchContext searchContext = buildSearchContext(relation, sourceFields, workingValues);
      var resolved =
          FormReferenceContextPolicy.resolve(
              source.document(),
              relation,
              targetFields,
              searchContext,
              organizationId,
              actorId,
              (scope, field) -> {
                if (scope == FormReferenceContextFilter.Source.FORM
                    && !readable(source.physicalModelId(), field, sourceContext)) {
                  throw new AccessDeniedException("Reference context field is not readable");
                }
              });
      if (!resolved.ready()) {
        return null;
      }
      String labelCol = targetFields.get(view.labelFieldId()).storageCode();
      var query =
          new RecordPageQuery(
              target.physicalModelId(),
              new RecordSchemaReference(target.physicalModelVersion(), target.storageChecksum()),
              0,
              2,
              List.of(labelCol),
              null,
              List.of(),
              resolved.condition());
      var authority =
          readAuthority.current(
              target,
              targetContext,
              new RecordCurrentTargetsQuery("1", null, query, null, 30_000),
              FormRecordReadAuthority.deadline());
      var page = dna.pageConditionedRecords(authority, query);
      if (page.total() == 1 && page.records().size() == 1) {
        return page.records().getFirst().id();
      }
      return null;
    } catch (ApplicationFormException | DnaRuntimeException | AccessDeniedException ignored) {
      // Fail closed without leaking inaccessible target rows; required validation handles missing values.
      return null;
    }
  }

  private static FormReferenceSearchContext buildSearchContext(
      final FormRelationDefinition relation,
      final Map<String, FormFieldDefinition> sourceFields,
      final Map<String, Object> workingValues) {
    var filters = relation.referenceView().contextFilters();
    if (filters.isEmpty()) {
      return null;
    }
    Map<String, FormValue> formInputs = new LinkedHashMap<>();
    for (var filter : filters) {
      if (filter.source() != FormReferenceContextFilter.Source.FORM) {
        continue;
      }
      FormFieldDefinition field = sourceFields.get(filter.sourceFieldId());
      if (field == null) {
        continue;
      }
      Object raw = workingValues.get(field.fieldId());
      FormValue literal = toFormValue(field.type(), raw);
      if (literal != null) {
        formInputs.put(field.fieldId(), literal);
      }
    }
    return formInputs.isEmpty() ? null : new FormReferenceSearchContext(formInputs, null);
  }

  private static FormValue toFormValue(final FormFieldType type, final Object raw) {
    if (raw == null) {
      return null;
    }
    String text = String.valueOf(raw).trim();
    if (text.isEmpty()) {
      return null;
    }
    FormValueKind kind =
        switch (type) {
          case BOOLEAN -> FormValueKind.BOOLEAN;
          case INT32, INT64 -> FormValueKind.INTEGER;
          case DECIMAL -> FormValueKind.DECIMAL;
          case DATE -> FormValueKind.DATE;
          case TIME -> FormValueKind.TIME;
          case DATETIME -> FormValueKind.DATETIME;
          case UUID -> FormValueKind.UUID;
          case JSON -> FormValueKind.JSON;
          case STRING, TEXT -> FormValueKind.STRING;
        };
    return new FormValue(kind, text);
  }

  private static boolean readable(
      final String model, final FormFieldDefinition field, final DnaInvocationContext context) {
    if (field == null || context == null) {
      return false;
    }
    String access =
        RecordPermissionModel.access(
            context.fieldPermissions(), model, field.fieldId(), field.storageCode());
    return !"HIDDEN".equals(access) && !"MASKED".equals(access);
  }
}
