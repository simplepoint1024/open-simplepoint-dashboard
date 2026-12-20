package org.simplepoint.plugin.portal.api.declarative;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the set of {@link PortalWidget}-annotated widget specification or config classes
 * contributed by an {@link AnnotatedPortalWidgetContributor} subclass.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ModulePortalWidgets {

  /** Ordered list of classes annotated with {@link PortalWidget}. */
  Class<?>[] value();
}
