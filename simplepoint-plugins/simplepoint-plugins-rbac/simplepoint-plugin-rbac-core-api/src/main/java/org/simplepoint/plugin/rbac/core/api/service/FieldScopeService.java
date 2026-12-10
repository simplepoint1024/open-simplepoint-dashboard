/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.rbac.core.api.service;

import java.util.Collection;
import org.simplepoint.api.base.BaseService;
import org.simplepoint.security.entity.FieldScope;
import org.simplepoint.security.entity.FieldScopeEntry;

/** Service interface for managing {@link FieldScope} entities. */
public interface FieldScopeService extends BaseService<FieldScope, String> {

  /** Returns available permission field keys grouped by resource identifier. */
  java.util.Map<String, java.util.List<String>> catalog();

  /** Field permission metadata for a single page resource. */
  record PageFields(
      String title,
      java.util.List<org.simplepoint.core.permission.PermissionModelDescriptor> models) {}

  /** Returns field permission metadata keyed by page resource code. */
  java.util.Map<String, PageFields> pageCatalog();

  /** Hierarchical resource node used for browsing configurable pages. */
  record ResourceNode(
      String id,
      String parentId,
      String title,
      String icon,
      String pageCode,
      boolean hasChildren) {}

  /** Pages child resource nodes under the specified parent identifier. */
  org.springframework.data.domain.Page<ResourceNode> resourceNodes(
      String parentId, org.springframework.data.domain.Pageable pageable);

  /** Returns field permission metadata for the given page resource code. */
  PageFields pageFields(String code);

  /** Configuration payload for creating or updating a field scope and its entries. */
  record Configuration(String name, String description, java.util.List<FieldScopeEntry> entries) {}

  /** Creates a new field scope along with its configured entries. */
  FieldScope createConfigured(Configuration configuration);

  /** Updates an existing field scope and replaces its configured entries. */
  FieldScope updateConfigured(String id, Configuration configuration);

  /**
   * Replaces all entries in the given field scope with the provided list.
   *
   * @param fieldScopeId the ID of the FieldScope to update
   * @param entries the new list of entries
   * @return the updated FieldScope
   */
  FieldScope replaceEntries(String fieldScopeId, Collection<FieldScopeEntry> entries);
}
