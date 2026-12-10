package org.simplepoint.core;

/**
 * Server-selected page resource for the current HTTP request. Never populated from a client header.
 */
public final class ResourcePolicyContext {
  private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

  private ResourcePolicyContext() {}

  /** Returns the active page resource code for the current thread, or {@code null} if unset. */
  public static String get() {
    return CURRENT.get();
  }

  /** Sets the active page resource code for the current thread, or clears it when blank. */
  public static void set(String resourceCode) {
    if (resourceCode == null || resourceCode.isBlank()) {
      CURRENT.remove();
    } else {
      CURRENT.set(resourceCode);
    }
  }

  /** Clears the active page resource code from the current thread. */
  public static void clear() {
    CURRENT.remove();
  }
}
