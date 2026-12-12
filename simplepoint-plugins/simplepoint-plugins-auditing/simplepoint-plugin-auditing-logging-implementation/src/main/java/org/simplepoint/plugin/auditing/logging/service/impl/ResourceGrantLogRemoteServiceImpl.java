/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.auditing.logging.service.impl;

import java.time.Instant;
import org.simplepoint.plugin.auditing.logging.api.entity.ResourceGrantLog;
import org.simplepoint.plugin.auditing.logging.api.pojo.command.ResourceGrantLogRecordCommand;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogRemoteService;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogService;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/**
 * Remote provider for resource grant log recording.
 */
@Service
@RemoteProvider
public class ResourceGrantLogRemoteServiceImpl implements ResourceGrantLogRemoteService {

  private final ResourceGrantLogService resourceGrantLogService;

  /**
   * Creates the remote provider backed by the local resource grant log service.
   *
   * @param resourceGrantLogService the resource grant log service
   */
  public ResourceGrantLogRemoteServiceImpl(final ResourceGrantLogService resourceGrantLogService) {
    this.resourceGrantLogService = resourceGrantLogService;
  }

  private static final int MAX_CHANGE_TYPE_LENGTH = 64;

  private static final int MAX_ACTION_LENGTH = 32;

  private static final int MAX_SUBJECT_TYPE_LENGTH = 32;

  private static final int MAX_SUBJECT_ID_LENGTH = 128;

  private static final int MAX_SUBJECT_LABEL_LENGTH = 256;

  private static final int MAX_TARGET_TYPE_LENGTH = 32;

  private static final int MAX_TARGET_SUMMARY_LENGTH = 2048;

  private static final int MAX_OPERATOR_ID_LENGTH = 128;

  private static final int MAX_TENANT_ID_LENGTH = 64;

  private static final int MAX_CONTEXT_ID_LENGTH = 64;

  private static final int MAX_SOURCE_SERVICE_LENGTH = 64;

  private static final int MAX_DESCRIPTION_LENGTH = 1024;

  private static final String ELLIPSIS = "...";

  @Override
  public void record(final ResourceGrantLogRecordCommand command) {
    ResourceGrantLog resourceGrantLog = new ResourceGrantLog();
    resourceGrantLog.setChangedAt(
        command.getChangedAt() == null ? Instant.now() : command.getChangedAt());
    resourceGrantLog.setChangeType(truncate(command.getChangeType(), MAX_CHANGE_TYPE_LENGTH));
    resourceGrantLog.setAction(truncate(command.getAction(), MAX_ACTION_LENGTH));
    resourceGrantLog.setSubjectType(truncate(command.getSubjectType(), MAX_SUBJECT_TYPE_LENGTH));
    resourceGrantLog.setSubjectId(truncate(command.getSubjectId(), MAX_SUBJECT_ID_LENGTH));
    resourceGrantLog.setSubjectLabel(
        truncate(command.getSubjectLabel(), MAX_SUBJECT_LABEL_LENGTH));
    resourceGrantLog.setTargetType(truncate(command.getTargetType(), MAX_TARGET_TYPE_LENGTH));
    resourceGrantLog.setTargetSummary(
        truncate(command.getTargetSummary(), MAX_TARGET_SUMMARY_LENGTH));
    resourceGrantLog.setTargetCount(command.getTargetCount());
    resourceGrantLog.setOperatorId(truncate(command.getOperatorId(), MAX_OPERATOR_ID_LENGTH));
    resourceGrantLog.setTenantId(truncate(command.getTenantId(), MAX_TENANT_ID_LENGTH));
    resourceGrantLog.setContextId(truncate(command.getContextId(), MAX_CONTEXT_ID_LENGTH));
    resourceGrantLog.setSourceService(
        truncate(command.getSourceService(), MAX_SOURCE_SERVICE_LENGTH));
    resourceGrantLog.setDescription(truncate(command.getDescription(), MAX_DESCRIPTION_LENGTH));
    resourceGrantLogService.create(resourceGrantLog);
  }

  static String truncate(final String value, final int maxLength) {
    if (value == null || value.length() <= maxLength) {
      return value;
    }
    if (maxLength <= ELLIPSIS.length()) {
      return value.substring(0, maxLength);
    }
    return value.substring(0, maxLength - ELLIPSIS.length()) + ELLIPSIS;
  }
}
