package org.simplepoint.plugin.auditing.logging.service.impl;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.plugin.auditing.logging.api.entity.ErrorLog;
import org.simplepoint.plugin.auditing.logging.api.entity.LoginLog;
import org.simplepoint.plugin.auditing.logging.api.entity.ResourceGrantLog;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Enriches auditing list rows with bounded {@code $displayLabels} projections via {@link
 * AuditIdentityDirectory#resolveGlobal}, strictly outside database transactions and respecting
 * field visibility policies.
 */
@Component
class AuditingIdentityLabelEnricher {

  private final AuditIdentityDirectory directory;

  AuditingIdentityLabelEnricher(final ObjectProvider<AuditIdentityDirectory> directoryProvider) {
    this.directory = directoryProvider == null ? null : directoryProvider.getIfAvailable();
  }

  void enrichErrorLogs(final Collection<? extends ErrorLog> rows) {
    if (directory == null || rows == null || rows.isEmpty()) {
      return;
    }
    boolean userVisible = visible(ErrorLog.class, "userId");
    boolean tenantVisible = visible(ErrorLog.class, "tenantId");
    if (!userVisible && !tenantVisible) {
      return;
    }
    Set<String> userIds = new LinkedHashSet<>();
    Set<String> tenantIds = new LinkedHashSet<>();
    for (ErrorLog row : rows) {
      if (userVisible) {
        addIfValid(userIds, row.getUserId());
      }
      if (tenantVisible) {
        addIfValid(tenantIds, row.getTenantId());
      }
    }
    GlobalAuditIdentityLabels labels = resolveSafely(userIds, tenantIds, Set.of());
    for (ErrorLog row : rows) {
      Map<String, ReferenceLabel> map = new LinkedHashMap<>();
      if (userVisible && validId(row.getUserId())) {
        map.put("userId", ReferenceLabel.of(row.getUserId(), labels.users().get(row.getUserId())));
      }
      if (tenantVisible && validId(row.getTenantId())) {
        map.put(
            "tenantId",
            ReferenceLabel.of(row.getTenantId(), labels.tenants().get(row.getTenantId())));
      }
      if (!map.isEmpty()) {
        row.setDisplayLabels(map);
      }
    }
  }

  void enrichLoginLogs(final Collection<? extends LoginLog> rows) {
    if (directory == null || rows == null || rows.isEmpty()) {
      return;
    }
    boolean tenantVisible = visible(LoginLog.class, "tenantId");
    if (!tenantVisible) {
      return;
    }
    Set<String> tenantIds = new LinkedHashSet<>();
    for (LoginLog row : rows) {
      addIfValid(tenantIds, row.getTenantId());
    }
    GlobalAuditIdentityLabels labels = resolveSafely(Set.of(), tenantIds, Set.of());
    for (LoginLog row : rows) {
      if (validId(row.getTenantId())) {
        row.setDisplayLabels(
            Map.of(
                "tenantId",
                ReferenceLabel.of(row.getTenantId(), labels.tenants().get(row.getTenantId()))));
      }
    }
  }

  void enrichResourceGrantLogs(final Collection<? extends ResourceGrantLog> rows) {
    if (directory == null || rows == null || rows.isEmpty()) {
      return;
    }
    boolean operatorVisible = visible(ResourceGrantLog.class, "operatorId");
    boolean tenantVisible = visible(ResourceGrantLog.class, "tenantId");
    boolean subjectVisible = visible(ResourceGrantLog.class, "subjectId");
    if (!operatorVisible && !tenantVisible && !subjectVisible) {
      return;
    }
    Set<String> userIds = new LinkedHashSet<>();
    Set<String> tenantIds = new LinkedHashSet<>();
    Set<String> roleIds = new LinkedHashSet<>();
    for (ResourceGrantLog row : rows) {
      if (operatorVisible) {
        addIfValid(userIds, row.getOperatorId());
      }
      if (tenantVisible) {
        addIfValid(tenantIds, row.getTenantId());
      }
      if (subjectVisible && validId(row.getSubjectId())) {
        if ("USER".equalsIgnoreCase(row.getSubjectType())) {
          addIfValid(userIds, row.getSubjectId());
        } else if ("ROLE".equalsIgnoreCase(row.getSubjectType())) {
          addIfValid(roleIds, row.getSubjectId());
        } else if ("TENANT".equalsIgnoreCase(row.getSubjectType())) {
          addIfValid(tenantIds, row.getSubjectId());
        }
      }
    }
    GlobalAuditIdentityLabels labels = resolveSafely(userIds, tenantIds, roleIds);
    for (ResourceGrantLog row : rows) {
      Map<String, ReferenceLabel> map = new LinkedHashMap<>();
      if (operatorVisible && validId(row.getOperatorId())) {
        map.put(
            "operatorId",
            ReferenceLabel.of(row.getOperatorId(), labels.users().get(row.getOperatorId())));
      }
      if (tenantVisible && validId(row.getTenantId())) {
        map.put(
            "tenantId",
            ReferenceLabel.of(row.getTenantId(), labels.tenants().get(row.getTenantId())));
      }
      if (subjectVisible && validId(row.getSubjectId())) {
        String resolvedSubject = row.getSubjectLabel();
        if (resolvedSubject == null || resolvedSubject.isBlank()) {
          if ("USER".equalsIgnoreCase(row.getSubjectType())) {
            resolvedSubject = labels.users().get(row.getSubjectId());
          } else if ("ROLE".equalsIgnoreCase(row.getSubjectType())) {
            resolvedSubject = labels.roles().get(row.getSubjectId());
          } else if ("TENANT".equalsIgnoreCase(row.getSubjectType())) {
            resolvedSubject = labels.tenants().get(row.getSubjectId());
          }
        }
        map.put("subjectId", ReferenceLabel.of(row.getSubjectId(), resolvedSubject));
      }
      if (!map.isEmpty()) {
        row.setDisplayLabels(map);
      }
    }
  }

  private GlobalAuditIdentityLabels resolveSafely(
      final Set<String> userIds, final Set<String> tenantIds, final Set<String> roleIds) {
    if (userIds.isEmpty() && tenantIds.isEmpty() && roleIds.isEmpty()) {
      return GlobalAuditIdentityLabels.EMPTY;
    }
    try {
      Set<String> boundedUsers = cap(userIds, 100);
      Set<String> boundedTenants = cap(tenantIds, 100 - Math.min(boundedUsers.size(), 50));
      Set<String> boundedRoles =
          cap(roleIds, Math.max(0, 200 - boundedUsers.size() - boundedTenants.size()));
      return directory.resolveGlobal(
          new GlobalAuditIdentityRequest(boundedUsers, boundedTenants, Set.of(), boundedRoles));
    } catch (RuntimeException ignored) {
      return GlobalAuditIdentityLabels.EMPTY;
    }
  }

  private static boolean visible(final Class<?> entityClass, final String field) {
    String access = FieldPermissionPolicy.access(entityClass, field);
    return !FieldPermissionPolicy.hidden(access) && !"MASKED".equals(access);
  }

  private static boolean validId(final String value) {
    return value != null
        && !value.isBlank()
        && value.codePointCount(0, value.length()) <= 64
        && value.equals(value.strip())
        && !"***".equals(value);
  }

  private static void addIfValid(final Set<String> target, final String value) {
    if (validId(value) && target.size() < 100) {
      target.add(value);
    }
  }

  private static Set<String> cap(final Set<String> values, final int limit) {
    if (values.isEmpty() || limit <= 0) {
      return Set.of();
    }
    if (values.size() <= limit) {
      return values;
    }
    Set<String> result = new LinkedHashSet<>();
    for (String value : values) {
      if (result.size() >= limit) {
        break;
      }
      result.add(value);
    }
    return result;
  }
}
