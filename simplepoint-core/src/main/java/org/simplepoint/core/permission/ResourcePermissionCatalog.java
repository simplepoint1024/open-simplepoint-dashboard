package org.simplepoint.core.permission;

import java.util.Map;

/** Local standard-controller capabilities, published with the owning module's resources. */
public interface ResourcePermissionCatalog {
  /** Returns the permission page descriptors indexed by page resource code. */
  Map<String, PermissionPageDescriptor> entries();
}
