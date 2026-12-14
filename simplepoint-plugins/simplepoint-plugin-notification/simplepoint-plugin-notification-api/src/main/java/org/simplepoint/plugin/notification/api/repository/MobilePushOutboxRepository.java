package org.simplepoint.plugin.notification.api.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Persistence contract for the transactional mobile push outbox. */
public interface MobilePushOutboxRepository extends BaseRepository<MobilePushOutbox, String> {

  /** Looks up an outbox record by its idempotent deduplication key. */
  Optional<MobilePushOutbox> findByDedupeKey(String dedupeKey);

  /** Reads the next bounded batch of due pending or retrying mobile push records. */
  List<MobilePushOutbox> findDueBatch(Instant now, Pageable pageable);

  /** Pages mobile push outbox records for operations inspection. */
  Page<MobilePushOutbox> findPage(
      MobilePushOutboxStatus status, String userId, String source, Pageable pageable);
}
