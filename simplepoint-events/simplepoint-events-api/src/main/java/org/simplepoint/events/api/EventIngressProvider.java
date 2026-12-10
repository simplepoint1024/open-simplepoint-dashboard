package org.simplepoint.events.api;

import java.util.HashSet;
import java.util.List;

/**
 * Expands one module's declared external contracts into provisioned, tenant-bound subscriptions.
 */
public interface EventIngressProvider {
  /** Returns the provisioned tenant-bound external ingress handlers declared by the module. */
  List<EventHandler> handlers();

  /** Shared validation for modular and independent hosts. No message values participate. */
  static List<EventHandler> verified(EventIngressProvider provider) {
    var handlers = List.copyOf(provider.handlers());
    var ids = new HashSet<String>();
    if (handlers.size() > 64) {
      throw new IllegalArgumentException("Too many external ingress queues");
    }
    for (var handler : handlers) {
      var subscription = handler.subscription();
      if (subscription.tenantId() == null
          || !subscription.producer().startsWith("ext-")
          || !ids.add(subscription.id())) {
        throw new IllegalArgumentException("Invalid external ingress subscription");
      }
    }
    return handlers;
  }
}
