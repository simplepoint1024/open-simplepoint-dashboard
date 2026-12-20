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
import org.simplepoint.plugin.auditing.logging.api.entity.ErrorLog;
import org.simplepoint.plugin.auditing.logging.api.repository.ErrorLogRepository;
import org.simplepoint.plugin.auditing.logging.api.service.ErrorLogService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Error log service implementation.
 */
@Service
public class ErrorLogServiceImpl extends BaseServiceImpl<ErrorLogRepository, ErrorLog, String> implements ErrorLogService {

  private final AuditingIdentityLabelEnricher labelEnricher;

  /**
   * Creates the service with the repository and details provider required by the base service.
   *
   * @param repository             the error log repository
   * @param detailsProviderService the details provider service
   */
  public ErrorLogServiceImpl(
      final ErrorLogRepository repository,
      final DetailsProviderService detailsProviderService
  ) {
    this(repository, detailsProviderService, null);
  }

  /** Creates the service with optional cross-scope identity display-label enrichment. */
  @Autowired
  public ErrorLogServiceImpl(
      final ErrorLogRepository repository,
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
  public <S extends ErrorLog> Page<S> limit(Map<String, String> attributes, Pageable pageable) {
    Map<String, String> normalizedAttributes = new LinkedHashMap<>();
    if (attributes != null) {
      normalizedAttributes.putAll(attributes);
    }
    // Background and startup errors do not run in a request/tenant context. Error logs are
    // system audit data, therefore only an explicit tenantId query parameter should scope
    // the result.
    normalizedAttributes.put("deletedAt", "is:null");
    Page<S> page = super.limit(normalizedAttributes, pageable);
    if (labelEnricher != null) {
      labelEnricher.enrichErrorLogs(page.getContent());
    }
    return page;
  }
}
