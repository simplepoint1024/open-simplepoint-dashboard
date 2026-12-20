package org.simplepoint.plugin.notification.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.WebhookSubscription;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;
import org.simplepoint.plugin.notification.api.repository.WebhookSubscriptionRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** JPA persistence for platform and tenant outbound webhook subscriptions. */
@Repository
public interface JpaWebhookSubscriptionRepository
    extends BaseRepository<WebhookSubscription, String>, WebhookSubscriptionRepository {

  @Override
  @Query("""
      select w from WebhookSubscription w
      where w.deletedAt is null
        and w.scopeType = :scopeType
        and ((:tenantId is null and w.tenantId is null) or w.tenantId = :tenantId)
        and lower(w.code) = lower(:code)
      """)
  Optional<WebhookSubscription> findActiveByScopeAndCode(
      @Param("scopeType") WebhookScopeType scopeType,
      @Param("tenantId") String tenantId,
      @Param("code") String code);

  @Override
  @Query("""
      select w from WebhookSubscription w
      where w.deletedAt is null
        and w.enabled = true
        and (
          w.scopeType = org.simplepoint.plugin.notification.api.model.WebhookScopeType.PLATFORM
          or (:tenantId is not null and w.tenantId = :tenantId)
        )
      order by w.createdAt desc, w.id desc
      """)
  List<WebhookSubscription> findEnabledForDispatch(@Param("tenantId") String tenantId);
}
