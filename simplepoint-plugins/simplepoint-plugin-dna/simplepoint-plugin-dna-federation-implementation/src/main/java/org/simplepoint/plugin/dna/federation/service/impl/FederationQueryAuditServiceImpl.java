package org.simplepoint.plugin.dna.federation.service.impl;

import static org.simplepoint.plugin.dna.federation.service.support.FederationServiceSupport.normalizeLikeQuery;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.plugin.dna.federation.api.entity.FederationQueryAudit;
import org.simplepoint.plugin.dna.federation.api.repository.FederationQueryAuditRepository;
import org.simplepoint.plugin.dna.federation.api.service.FederationQueryAuditService;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Federation query audit service implementation.
 */
@Service
public class FederationQueryAuditServiceImpl
    extends BaseServiceImpl<FederationQueryAuditRepository, FederationQueryAudit, String>
    implements FederationQueryAuditService {

  private final FederationQueryAuditRepository repository;
  private final AuditIdentityDirectory auditIdentityDirectory;

  /**
   * Creates a federation query audit service implementation.
   *
   * @param repository             audit repository
   * @param detailsProviderService details provider service
   */
  public FederationQueryAuditServiceImpl(
      final FederationQueryAuditRepository repository,
      final DetailsProviderService detailsProviderService
  ) {
    this(repository, detailsProviderService, null);
  }

  /**
   * Creates a federation query audit service implementation with identity label enrichment.
   *
   * @param repository                    audit repository
   * @param detailsProviderService        details provider service
   * @param auditIdentityDirectoryProvider optional global audit identity directory provider
   */
  @Autowired
  public FederationQueryAuditServiceImpl(
      final FederationQueryAuditRepository repository,
      final DetailsProviderService detailsProviderService,
      final ObjectProvider<AuditIdentityDirectory> auditIdentityDirectoryProvider
  ) {
    super(repository, detailsProviderService);
    this.repository = repository;
    this.auditIdentityDirectory =
        auditIdentityDirectoryProvider == null
            ? null
            : auditIdentityDirectoryProvider.getIfAvailable();
  }

  /** {@inheritDoc} */
  @Override
  public Optional<FederationQueryAudit> findActiveById(final String id) {
    return repository.findActiveById(id);
  }

  /** {@inheritDoc} */
  @Override
  public <S extends FederationQueryAudit> Page<S> limit(final Map<String, String> attributes, final Pageable pageable) {
    Map<String, String> normalized = new LinkedHashMap<>();
    if (attributes != null) {
      normalized.putAll(attributes);
    }
    normalized.put("deletedAt", "is:null");
    normalizeLikeQuery(normalized, "catalogCode");
    normalizeLikeQuery(normalized, "viewCode");
    normalizeLikeQuery(normalized, "status");
    Page<S> page = super.limit(normalized, pageable);
    enrichDisplayLabels(page);
    return page;
  }

  private void enrichDisplayLabels(final Page<? extends FederationQueryAudit> page) {
    if (auditIdentityDirectory == null || page == null || page.isEmpty()) {
      return;
    }
    String access = FieldPermissionPolicy.access(FederationQueryAudit.class, "executedBy");
    if (FieldPermissionPolicy.hidden(access) || "MASKED".equals(access)) {
      return;
    }
    Set<String> userIds = new LinkedHashSet<>();
    for (FederationQueryAudit row : page.getContent()) {
      String uid = row.getExecutedBy();
      if (uid != null
          && !uid.isBlank()
          && uid.codePointCount(0, uid.length()) <= 64
          && uid.equals(uid.strip())
          && !"***".equals(uid)
          && userIds.size() < 100) {
        userIds.add(uid);
      }
    }
    if (userIds.isEmpty()) {
      return;
    }
    GlobalAuditIdentityLabels labels;
    try {
      labels =
          auditIdentityDirectory.resolveGlobal(
              new GlobalAuditIdentityRequest(userIds, Set.of(), Set.of(), Set.of()));
    } catch (RuntimeException ignored) {
      labels = GlobalAuditIdentityLabels.EMPTY;
    }
    for (FederationQueryAudit row : page.getContent()) {
      String uid = row.getExecutedBy();
      if (uid != null && !uid.isBlank()) {
        row.setDisplayLabels(Map.of("executedBy", ReferenceLabel.of(uid, labels.users().get(uid))));
      }
    }
  }
}
