package org.simplepoint.plugin.notification.api.repository;

import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.WebhookDelivery;

/** Persistence contract for outbound webhook delivery and dead-letter logs. */
public interface WebhookDeliveryRepository extends BaseRepository<WebhookDelivery, String> {}
