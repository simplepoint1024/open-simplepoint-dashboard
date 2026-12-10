package org.simplepoint.core.permission;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Explicit contract for a projection controller that does not extend BaseController. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
public @interface PermissionPage {
  /** Returns the page resource code governed by this controller. */
  String value();

  /** Returns the primary entity or projection model class for this page. */
  Class<?> model();
}
