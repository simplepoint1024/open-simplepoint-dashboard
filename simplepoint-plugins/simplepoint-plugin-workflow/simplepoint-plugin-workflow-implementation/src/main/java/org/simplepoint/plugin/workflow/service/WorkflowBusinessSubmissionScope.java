package org.simplepoint.plugin.workflow.service;

import java.util.function.Supplier;

/** A verified business-service invocation owns process creation for a durable business intent. */
final class WorkflowBusinessSubmissionScope {
  private static final ThreadLocal<java.util.Set<String>> ACTIVE = new ThreadLocal<>();

  private WorkflowBusinessSubmissionScope() {}

  static boolean active() {
    return ACTIVE.get() != null;
  }

  static java.util.Set<String> completionWaits() {
    var waits = ACTIVE.get();
    return waits == null ? java.util.Set.of() : waits;
  }

  static <T> T call(java.util.Collection<String> waits, Supplier<T> operation) {
    var previous = ACTIVE.get();
    ACTIVE.set(java.util.Set.copyOf(waits));
    try {
      return operation.get();
    } finally {
      if (previous == null) {
        ACTIVE.remove();
      } else {
        ACTIVE.set(previous);
      }
    }
  }
}
