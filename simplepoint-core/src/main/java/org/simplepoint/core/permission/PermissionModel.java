package org.simplepoint.core.permission;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Overrides the standard entity permission contract; infrastructure models can opt out. */
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface PermissionModel {
  /** Returns the associated page resource code, or an empty string to use the default. */
  String page() default "";

  /** Returns whether row-level data permissions apply to this model. */
  boolean data() default true;

  /** Returns whether field-level permissions apply to this model. */
  boolean fields() default true;

  /** Returns the entity field name storing the record owner identifier. */
  String owner() default "createdBy";

  /** Returns the entity field name storing the record department identifier. */
  String department() default "createOrgDeptId";
}
