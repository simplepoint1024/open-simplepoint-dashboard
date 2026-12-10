package org.simplepoint.events.api;

import java.util.function.Predicate;

/** Rechecks a targeted publication outside the outbox transaction, including on audited replay. */
public interface EventDispatchPolicy {
  /** Returns the publication type and schema version governed by this dispatch policy. */
  EventPublication publication();

  /** Returns a current projection or null when delivery was suppressed. Wire identity is fixed. */
  EventMessage prepare(EventMessage event, Predicate<EventMessage> fits);

  /** Observes broker confirmation. A retry still carries the original event identity. */
  default void confirmed(EventMessage event) {}
}
