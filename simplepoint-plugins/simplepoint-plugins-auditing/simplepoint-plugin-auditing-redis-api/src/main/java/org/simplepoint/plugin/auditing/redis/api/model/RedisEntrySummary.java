/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.auditing.redis.api.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.simplepoint.api.schema.DictionaryField;

/** Redis entry summary for list pages. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RedisEntrySummary {
  private String key;
  @DictionaryField("auditing.redis.type")
  private RedisEntryType type;
  private Long ttlSeconds;

  @org.simplepoint.core.annotation.PermissionFields(
      resource = RedisEntrySummary.class,
      value = "ttlSeconds")
  private Boolean persistent;

  private Long size;
  private String valuePreview;

  @org.simplepoint.core.annotation.PermissionFields(
      resource = RedisEntrySummary.class,
      value = "type")
  private Boolean editable;
}
