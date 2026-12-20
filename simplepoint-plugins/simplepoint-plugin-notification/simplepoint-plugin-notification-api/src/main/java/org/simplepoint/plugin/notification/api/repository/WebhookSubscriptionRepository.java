package org.simplepoint.plugin.notification.api.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.WebhookSubscription;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;

/** Persistence contract for outbound webhook subscriptions. */
public interface WebhookSubscriptionRepository extends BaseRepository<WebhookSubscription, String> {

  /** Finds one active webhook subscription by scope, optional tenant, and code. */
  Optional<WebhookSubscription> findActiveByScopeAndCode(
      WebhookScopeType scopeType, String tenantId, String code);

  /** Lists active enabled subscriptions eligible to receive an event for {@code tenantId}. */
  List<WebhookSubscription> findEnabledForDispatch(String tenantId);
}
