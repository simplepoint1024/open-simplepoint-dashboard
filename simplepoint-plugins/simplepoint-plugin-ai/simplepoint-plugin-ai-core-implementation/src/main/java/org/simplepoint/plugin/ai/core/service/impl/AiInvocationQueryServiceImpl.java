package org.simplepoint.plugin.ai.core.service.impl;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.plugin.ai.core.api.entity.AiInvocationRecord;
import org.simplepoint.plugin.ai.core.api.repository.AiInvocationRecordRepository;
import org.simplepoint.plugin.ai.core.api.service.AiInvocationQueryService;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** Scope-isolated, read-only invocation ledger query service. */
@Service
public class AiInvocationQueryServiceImpl
    extends BaseServiceImpl<AiInvocationRecordRepository, AiInvocationRecord, String>
    implements AiInvocationQueryService {

  private final AiScopeAccessPolicy scopeAccessPolicy;
  private final AuditIdentityDirectory auditIdentityDirectory;

  /** Creates the query service without identity label enrichment. */
  public AiInvocationQueryServiceImpl(
      final AiInvocationRecordRepository repository,
      final DetailsProviderService detailsProviderService,
      final AiScopeAccessPolicy scopeAccessPolicy) {
    this(repository, detailsProviderService, scopeAccessPolicy, null);
  }

  /** Creates the query service. */
  @Autowired
  public AiInvocationQueryServiceImpl(
      final AiInvocationRecordRepository repository,
      final DetailsProviderService detailsProviderService,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final ObjectProvider<AuditIdentityDirectory> auditIdentityDirectoryProvider) {
    super(repository, detailsProviderService);
    this.scopeAccessPolicy = scopeAccessPolicy;
    this.auditIdentityDirectory =
        auditIdentityDirectoryProvider == null
            ? null
            : auditIdentityDirectoryProvider.getIfAvailable();
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return false;
  }

  @Override
  public <S extends AiInvocationRecord> Page<S> limit(
      final Map<String, String> attributes,
      final Pageable pageable) {
    Map<String, String> filters = new LinkedHashMap<>();
    if (attributes != null) {
      filters.putAll(attributes);
    }
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    Page<S> page =
        super.limitScoped(
            filters,
            Map.of(
                "scopeType",
                scope.scopeType().name(),
                "tenantId",
                scope.tenantId() == null ? "is:null" : "equals:" + scope.tenantId()),
            pageable);
    enrichDisplayLabels(page);
    return page;
  }

  private void enrichDisplayLabels(final Page<? extends AiInvocationRecord> page) {
    if (auditIdentityDirectory == null || page == null || page.isEmpty()) {
      return;
    }
    String userAccess = FieldPermissionPolicy.access(AiInvocationRecord.class, "userId");
    String tenantAccess = FieldPermissionPolicy.access(AiInvocationRecord.class, "tenantId");
    boolean userVisible =
        !FieldPermissionPolicy.hidden(userAccess) && !"MASKED".equals(userAccess);
    boolean tenantVisible =
        !FieldPermissionPolicy.hidden(tenantAccess) && !"MASKED".equals(tenantAccess);
    if (!userVisible && !tenantVisible) {
      return;
    }
    Set<String> userIds = new LinkedHashSet<>();
    Set<String> tenantIds = new LinkedHashSet<>();
    for (AiInvocationRecord row : page.getContent()) {
      if (userVisible && validId(row.getUserId()) && userIds.size() < 100) {
        userIds.add(row.getUserId());
      }
      if (tenantVisible && validId(row.getTenantId()) && tenantIds.size() < 100) {
        tenantIds.add(row.getTenantId());
      }
    }
    if (userIds.isEmpty() && tenantIds.isEmpty()) {
      return;
    }
    GlobalAuditIdentityLabels labels;
    try {
      labels =
          auditIdentityDirectory.resolveGlobal(
              new GlobalAuditIdentityRequest(userIds, tenantIds, Set.of(), Set.of()));
    } catch (RuntimeException ignored) {
      labels = GlobalAuditIdentityLabels.EMPTY;
    }
    for (AiInvocationRecord row : page.getContent()) {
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

  private static boolean validId(final String value) {
    return value != null
        && !value.isBlank()
        && value.codePointCount(0, value.length()) <= 64
        && value.equals(value.strip())
        && !"***".equals(value);
  }
}
