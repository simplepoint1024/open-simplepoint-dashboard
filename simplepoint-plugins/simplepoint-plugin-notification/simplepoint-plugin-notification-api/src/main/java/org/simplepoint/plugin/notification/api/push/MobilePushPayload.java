package org.simplepoint.plugin.notification.api.push;

import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;

/**
 * Sanitized outbound mobile push envelope.
 *
 * <p>Must never carry field-scoped sensitive business record content; mobile clients fetch
 * authorized detail payloads from their configured server after opening {@code routePath}.
 */
public record MobilePushPayload(
    String pushId,
    String serverId,
    String tenantId,
    String userId,
    MobilePlatform platform,
    MobilePushChannel channel,
    String pushToken,
    String source,
    NotificationPriority priority,
    String title,
    String routePath
) {}
