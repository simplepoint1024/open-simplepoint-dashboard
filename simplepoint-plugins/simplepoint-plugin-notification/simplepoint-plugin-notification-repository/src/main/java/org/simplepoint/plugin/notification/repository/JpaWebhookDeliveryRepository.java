package org.simplepoint.plugin.notification.repository;

import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.WebhookDelivery;
import org.simplepoint.plugin.notification.api.repository.WebhookDeliveryRepository;
import org.springframework.stereotype.Repository;

/** JPA persistence for outbound webhook delivery and dead-letter logs. */
@Repository
public interface JpaWebhookDeliveryRepository
    extends BaseRepository<WebhookDelivery, String>, WebhookDeliveryRepository {}
