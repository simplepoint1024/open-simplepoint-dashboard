package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordReferenceLabel;
import org.simplepoint.plugin.app.form.component.IdentityComponentsContributor;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.UserDirectoryEntry;
import org.simplepoint.plugin.rbac.core.api.service.UserDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.AuditIdentityRequest;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Adds response-only names after record/field authorization; never changes storage or snapshots.
 */
@Component
public class FormRecordIdentityLabels {
  private static final Set<String> FIELDS =
      Set.of("tenantId", "createdBy", "updatedBy", "createOrgDeptId");
  private final AuditIdentityDirectory directory;
  private final @Nullable UserDirectory userDirectory;

  /** Uses the platform's narrow service contract, not management endpoints or foreign tables. */
  public FormRecordIdentityLabels(final AuditIdentityDirectory directory) {
    this(directory, null);
  }

  /** Uses tenant audit labels plus optional global account fallback for onboarding/offboarding. */
  @Autowired
  public FormRecordIdentityLabels(
      final AuditIdentityDirectory directory,
      @Autowired(required = false) @Nullable final UserDirectory userDirectory) {
    this.directory = directory;
    this.userDirectory = userDirectory;
  }

  ApplicationFormRecordView decorate(final String tenant, final ApplicationFormRecordView record) {
    return decorate(tenant, null, List.of(record)).getFirst();
  }

  ApplicationFormRecordView decorate(
      final String tenant,
      final ApplicationFormDocument document,
      final ApplicationFormRecordView record) {
    return decorate(tenant, document, List.of(record)).getFirst();
  }

  List<ApplicationFormRecordView> decorate(
      final String tenant, final List<ApplicationFormRecordView> records) {
    return decorate(tenant, null, records);
  }

  List<ApplicationFormRecordView> decorate(
      final String tenant,
      final ApplicationFormDocument document,
      final List<ApplicationFormRecordView> records) {
    if (records == null || records.isEmpty()) {
      return List.of();
    }
    Map<String, IdentityFieldSpec> businessFields = identityFields(document);
    Set<Reference> references = new LinkedHashSet<>();
    Set<String> globalFallbackUserIds = new LinkedHashSet<>();
    boolean tenantVisible = false;
    for (var record : records) {
      for (var field : FIELDS) {
        String id = identity(record.systemValues().get(field));
        if (id == null) {
          continue;
        }
        if (field.equals("tenantId")) {
          tenantVisible |= tenant.equals(id);
        } else {
          references.add(
              new Reference(
                  field.equals("createOrgDeptId") ? IdentityKind.DEPARTMENT : IdentityKind.USER,
                  id));
        }
      }
      tenantVisible |=
          collectBusinessReferences(
              tenant, businessFields, record.values(), references, globalFallbackUserIds);
    }
    ResolvedNames resolved =
        resolveDirectoryNames(tenant, tenantVisible, references, globalFallbackUserIds);

    List<ApplicationFormRecordView> result = new ArrayList<>(records.size());
    for (var record : records) {
      Map<String, FormRecordReferenceLabel> labels = new LinkedHashMap<>();
      for (var field : FIELDS) {
        String id = identity(record.systemValues().get(field));
        if (id != null) {
          String name =
              field.equals("tenantId")
                  ? tenant.equals(id) ? resolved.tenantName() : null
                  : resolved
                      .names()
                      .get(
                          new Reference(
                              field.equals("createOrgDeptId")
                                  ? IdentityKind.DEPARTMENT
                                  : IdentityKind.USER,
                              id));
          labels.put(field, new FormRecordReferenceLabel(id, name));
        }
      }
      Map<String, FormRecordReferenceLabel> valueLabels =
          projectBusinessLabels(tenant, businessFields, record.values(), resolved);
      result.add(
          new ApplicationFormRecordView(
              record.id(),
              record.version(),
              record.state(),
              record.values(),
              record.systemValues(),
              labels,
              record.referenceSnapshots(),
              valueLabels));
    }
    return List.copyOf(result);
  }

  /** Resolves response-only labels for one authorized root-level value map (e.g. mapping output). */
  Map<String, FormRecordReferenceLabel> resolveValues(
      final String tenant,
      final ApplicationFormDocument document,
      final Map<String, Object> values) {
    if (values == null || values.isEmpty()) {
      return Map.of();
    }
    return resolveValuesBatch(tenant, document, List.of(values)).getFirst();
  }

  /**
   * Resolves response-only labels for a batch of authorized root-level value maps (e.g. LIVE
   * reference projections) in bounded directory batches.
   */
  List<Map<String, FormRecordReferenceLabel>> resolveValuesBatch(
      final String tenant,
      final ApplicationFormDocument document,
      final List<Map<String, Object>> rows) {
    if (rows == null || rows.isEmpty()) {
      return List.of();
    }
    Map<String, IdentityFieldSpec> businessFields = identityFields(document);
    if (tenant == null || tenant.isBlank() || businessFields.isEmpty()) {
      return rows.stream().map(ignored -> Map.<String, FormRecordReferenceLabel>of()).toList();
    }
    Set<Reference> references = new LinkedHashSet<>();
    Set<String> globalFallbackUserIds = new LinkedHashSet<>();
    boolean tenantVisible = false;
    for (var row : rows) {
      if (row != null && !row.isEmpty()) {
        tenantVisible |=
            collectBusinessReferences(tenant, businessFields, row, references, globalFallbackUserIds);
      }
    }
    if (!tenantVisible && references.isEmpty()) {
      return rows.stream().map(ignored -> Map.<String, FormRecordReferenceLabel>of()).toList();
    }
    ResolvedNames resolved =
        resolveDirectoryNames(tenant, tenantVisible, references, globalFallbackUserIds);
    List<Map<String, FormRecordReferenceLabel>> result = new ArrayList<>(rows.size());
    for (var row : rows) {
      result.add(
          row == null || row.isEmpty()
              ? Map.of()
              : Map.copyOf(projectBusinessLabels(tenant, businessFields, row, resolved)));
    }
    return List.copyOf(result);
  }

  private boolean collectBusinessReferences(
      final String tenant,
      final Map<String, IdentityFieldSpec> businessFields,
      final Map<String, Object> values,
      final Set<Reference> references,
      final Set<String> globalFallbackUserIds) {
    boolean tenantVisible = false;
    for (var entry : businessFields.entrySet()) {
      IdentityFieldSpec spec = entry.getValue();
      Object rawValue = values.get(entry.getKey());
      if (rawValue == null) {
        continue;
      }
      if (spec.kind() == IdentityKind.TENANT) {
        String id = identity(rawValue);
        if (id != null) {
          tenantVisible |= tenant.equals(id);
        }
      } else if (spec.kind() == IdentityKind.ROLE_ID
          || spec.kind() == IdentityKind.ROLE_AUTHORITY) {
        for (String roleKey : FormComponentValues.extractRoleValues(rawValue, spec.multiple())) {
          references.add(new Reference(spec.kind(), roleKey));
        }
      } else if (spec.kind() == IdentityKind.USER && isMultiValue(rawValue)) {
        for (String userId : FormComponentValues.extractRoleValues(rawValue, true)) {
          references.add(new Reference(IdentityKind.USER, userId));
          globalFallbackUserIds.add(userId);
        }
      } else {
        String id = identity(rawValue);
        if (id != null) {
          references.add(new Reference(spec.kind(), id));
          if (spec.kind() == IdentityKind.USER) {
            globalFallbackUserIds.add(id);
          }
        }
      }
    }
    return tenantVisible;
  }

  private ResolvedNames resolveDirectoryNames(
      final String tenant,
      final boolean tenantVisible,
      final Set<Reference> references,
      final Set<String> globalFallbackUserIds) {
    Map<Reference, String> names = new LinkedHashMap<>();
    String tenantName = null;
    var ordered = new ArrayList<>(references);
    for (int offset = 0; offset < ordered.size() || offset == 0 && tenantVisible; offset += 100) {
      Set<String> users = new LinkedHashSet<>();
      Set<String> departments = new LinkedHashSet<>();
      Set<String> roleAuthorities = new LinkedHashSet<>();
      Set<String> roleIds = new LinkedHashSet<>();
      var batch = ordered.subList(offset, Math.min(offset + 100, ordered.size()));
      for (var reference : batch) {
        switch (reference.kind()) {
          case USER -> users.add(reference.id());
          case DEPARTMENT -> departments.add(reference.id());
          case ROLE_ID -> roleIds.add(reference.id());
          case ROLE_AUTHORITY -> roleAuthorities.add(reference.id());
          case TENANT -> {}
          default -> {}
        }
      }
      try {
        var result =
            directory.resolve(
                new AuditIdentityRequest(
                    tenant,
                    tenantVisible && offset == 0,
                    users,
                    departments,
                    roleAuthorities,
                    roleIds));
        if (result == null || !tenant.equals(result.tenantId())) {
          throw new IllegalStateException("Audit label response scope mismatch");
        }
        if (offset == 0 && tenantVisible) {
          tenantName = label(result.tenantName());
        }
        for (var reference : batch) {
          String resolved =
              switch (reference.kind()) {
                case USER -> result.users().get(reference.id());
                case DEPARTMENT -> result.departments().get(reference.id());
                case ROLE_ID -> result.roleLabelsById().get(reference.id());
                case ROLE_AUTHORITY -> result.roles().get(reference.id());
                case TENANT -> null;
              };
          names.put(reference, label(resolved));
        }
      } catch (RuntimeException failure) {
        // Names are optional presentation metadata. Existing authorized records remain available.
        LoggerFactory.getLogger(FormRecordIdentityLabels.class)
            .warn("Audit identity labels unavailable ({})", failure.getClass().getSimpleName());
      }
    }

    // Fallback to global UserDirectory for pre-onboarding or offboarded business user fields.
    if (userDirectory != null && !globalFallbackUserIds.isEmpty()) {
      List<String> unresolvedUsers =
          globalFallbackUserIds.stream()
              .filter(id -> names.get(new Reference(IdentityKind.USER, id)) == null)
              .toList();
      for (int offset = 0; offset < unresolvedUsers.size(); offset += 100) {
        var batch = unresolvedUsers.subList(offset, Math.min(offset + 100, unresolvedUsers.size()));
        try {
          Map<String, UserDirectoryEntry> resolved = userDirectory.resolveByIds(batch);
          if (resolved != null) {
            resolved.forEach(
                (id, entry) -> {
                  String display = entry == null ? null : label(entry.name());
                  if (display == null && entry != null) {
                    display = label(entry.email());
                  }
                  if (display != null) {
                    names.put(new Reference(IdentityKind.USER, id), display);
                  }
                });
          }
        } catch (RuntimeException failure) {
          LoggerFactory.getLogger(FormRecordIdentityLabels.class)
              .warn("User directory fallback labels unavailable ({})",
                  failure.getClass().getSimpleName());
        }
      }
    }
    return new ResolvedNames(tenantName, names);
  }

  private Map<String, FormRecordReferenceLabel> projectBusinessLabels(
      final String tenant,
      final Map<String, IdentityFieldSpec> businessFields,
      final Map<String, Object> values,
      final ResolvedNames resolved) {
    Map<String, FormRecordReferenceLabel> valueLabels = new LinkedHashMap<>();
    for (var entry : businessFields.entrySet()) {
      IdentityFieldSpec spec = entry.getValue();
      Object rawValue = values.get(entry.getKey());
      if (rawValue == null) {
        continue;
      }
      if (spec.kind() == IdentityKind.ROLE_ID
          || spec.kind() == IdentityKind.ROLE_AUTHORITY
          || (spec.kind() == IdentityKind.USER && isMultiValue(rawValue))) {
        boolean multiple = spec.kind() == IdentityKind.USER || spec.multiple();
        List<String> keys = FormComponentValues.extractRoleValues(rawValue, multiple);
        if (!keys.isEmpty()) {
          List<String> resolvedNames = new ArrayList<>(keys.size());
          for (String key : keys) {
            String name = resolved.names().get(new Reference(spec.kind(), key));
            if (name != null) {
              resolvedNames.add(name);
            }
          }
          String display =
              resolvedNames.isEmpty() ? null : boundedLabel(String.join("、", resolvedNames));
          String refId = rawValue instanceof String text ? text : String.join(",", keys);
          if (isSupportedReferenceId(refId)) {
            valueLabels.put(entry.getKey(), new FormRecordReferenceLabel(refId, display));
          }
        }
        continue;
      }
      String id = identity(rawValue);
      if (id != null) {
        String name =
            spec.kind() == IdentityKind.TENANT
                ? tenant.equals(id) ? resolved.tenantName() : null
                : resolved.names().get(new Reference(spec.kind(), id));
        valueLabels.put(entry.getKey(), new FormRecordReferenceLabel(id, name));
      }
    }
    return valueLabels;
  }

  private static boolean isMultiValue(final Object rawValue) {
    if (rawValue instanceof List<?>) {
      return true;
    }
    if (rawValue instanceof String text) {
      String trimmed = text.strip();
      return trimmed.startsWith("[") && trimmed.endsWith("]");
    }
    return false;
  }

  /** Extracts root business fields bound to platform user/role/department/tenant pickers. */
  static Set<String> identityFieldIds(final ApplicationFormDocument document) {
    return identityFields(document).keySet();
  }

  private static Map<String, IdentityFieldSpec> identityFields(
      final ApplicationFormDocument document) {
    if (document == null || document.scenes() == null) {
      return Map.of();
    }
    Map<String, IdentityFieldSpec> fields = new LinkedHashMap<>();
    for (var scene : document.scenes()) {
      collectIdentityFields(scene.root(), fields);
    }
    return fields;
  }

  private static void collectIdentityFields(
      final FormComponentDefinition component, final Map<String, IdentityFieldSpec> fields) {
    if (component == null) {
      return;
    }
    if (component.fieldId() != null) {
      switch (component.componentType()) {
        case "field.user" ->
            fields.putIfAbsent(component.fieldId(), new IdentityFieldSpec(IdentityKind.USER, false));
        case "field.role" -> {
          boolean byId =
              IdentityComponentsContributor.DIR_ROLE_IDS.equals(
                  IdentityComponentsContributor.roleDirectory(component));
          boolean multiple = IdentityComponentsContributor.roleMultiple(component);
          fields.putIfAbsent(
              component.fieldId(),
              new IdentityFieldSpec(
                  byId ? IdentityKind.ROLE_ID : IdentityKind.ROLE_AUTHORITY, multiple));
        }
        case "field.organization" ->
            fields.putIfAbsent(
                component.fieldId(), new IdentityFieldSpec(IdentityKind.DEPARTMENT, false));
        case "field.tenant" ->
            fields.putIfAbsent(
                component.fieldId(), new IdentityFieldSpec(IdentityKind.TENANT, false));
        default -> {}
      }
    }
    if (component.children() != null) {
      for (var child : component.children()) {
        collectIdentityFields(child, fields);
      }
    }
  }

  private static String identity(final Object value) {
    return value instanceof String text
            && !text.isBlank()
            && text.length() <= 64
            && text.equals(text.strip())
            && !"***".equals(text)
        ? text
        : null;
  }

  private static String label(final String value) {
    return value != null && !value.isBlank() && value.codePointCount(0, value.length()) <= 256
        ? value
        : null;
  }

  private static String boundedLabel(final String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    if (value.codePointCount(0, value.length()) <= 256) {
      return value;
    }
    int cut = value.offsetByCodePoints(0, 255);
    return value.substring(0, cut) + "…";
  }

  private static boolean isSupportedReferenceId(final String id) {
    if (id == null || id.isBlank() || "***".equals(id)) {
      return false;
    }
    return id.length() <= 64 || (id.startsWith("[") && id.endsWith("]") && id.length() <= 4096);
  }

  private enum IdentityKind {
    USER,
    DEPARTMENT,
    TENANT,
    ROLE_ID,
    ROLE_AUTHORITY
  }

  private record IdentityFieldSpec(IdentityKind kind, boolean multiple) {}

  private record Reference(IdentityKind kind, String id) {}

  private record ResolvedNames(String tenantName, Map<Reference, String> names) {}
}
