package org.simplepoint.plugin.notification.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** JPA persistence for the transactional mobile push outbox. */
@Repository
public interface JpaMobilePushOutboxRepository
    extends BaseRepository<MobilePushOutbox, String>, MobilePushOutboxRepository {

  @Override
  @Query("""
      select o from MobilePushOutbox o
      where o.dedupeKey = :dedupeKey
        and o.deletedAt is null
      """)
  Optional<MobilePushOutbox> findByDedupeKey(@Param("dedupeKey") String dedupeKey);

  @Override
  @Query("""
      select o from MobilePushOutbox o
      where o.status in (
          org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus.PENDING,
          org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus.RETRY
        )
        and o.nextAttemptAt <= :now
        and o.deletedAt is null
      order by o.nextAttemptAt asc, o.id asc
      """)
  List<MobilePushOutbox> findDueBatch(
      @Param("now") Instant now,
      Pageable pageable
  );

  @Override
  @Query("""
      select o from MobilePushOutbox o
      where o.deletedAt is null
        and (:status is null or o.status = :status)
        and (:userId is null or o.userId = :userId)
        and (:source is null or o.source = :source)
      order by o.createdAt desc, o.id desc
      """)
  Page<MobilePushOutbox> findPage(
      @Param("status") MobilePushOutboxStatus status,
      @Param("userId") String userId,
      @Param("source") String source,
      Pageable pageable);
}
