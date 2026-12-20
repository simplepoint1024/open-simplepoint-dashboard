/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.auditing.logging.service.impl;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.plugin.auditing.logging.api.entity.LoginLog;
import org.simplepoint.plugin.auditing.logging.api.repository.LoginLogRepository;
import org.simplepoint.plugin.auditing.logging.api.service.LoginLogService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Login log service implementation.
 */
@Service
public class LoginLogServiceImpl extends BaseServiceImpl<LoginLogRepository, LoginLog, String> implements LoginLogService {

  private final AuditingIdentityLabelEnricher labelEnricher;

  /**
   * Creates the service with the repository and details provider required by the base service.
   *
   * @param repository             the login log repository
   * @param detailsProviderService the details provider service
   */
  public LoginLogServiceImpl(
      final LoginLogRepository repository,
      final DetailsProviderService detailsProviderService
  ) {
    this(repository, detailsProviderService, null);
  }

  /** Creates the service with optional cross-scope identity display-label enrichment. */
  @Autowired
  public LoginLogServiceImpl(
      final LoginLogRepository repository,
      final DetailsProviderService detailsProviderService,
      final ObjectProvider<AuditingIdentityLabelEnricher> labelEnricherProvider
  ) {
    super(repository, detailsProviderService);
    this.labelEnricher =
        labelEnricherProvider == null ? null : labelEnricherProvider.getIfAvailable();
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return false;
  }

  @Override
  public <S extends LoginLog> Page<S> limit(Map<String, String> attributes, Pageable pageable) {
    Map<String, String> normalizedAttributes = new LinkedHashMap<>();
    if (attributes != null) {
      normalizedAttributes.putAll(attributes);
    }
    // Login happens before a tenant workspace is selected, so login events are commonly
    // platform-scoped and have no tenant id. This is a system audit endpoint; callers may
    // still provide an explicit tenantId filter, but the active UI context must not hide
    // platform events.
    normalizedAttributes.put("deletedAt", "is:null");
    Page<S> page = super.limit(normalizedAttributes, pageable);
    if (labelEnricher != null) {
      labelEnricher.enrichLoginLogs(page.getContent());
    }
    return page;
  }
}
