package org.simplepoint.plugin.mail.repository;

import java.time.Instant;
import java.util.Collection;
import org.simplepoint.plugin.mail.api.entity.MailMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for persisted outbound mail dispatch records. */
@Repository
public interface MailMessageRepository
    extends JpaRepository<MailMessageEntity, String>, JpaSpecificationExecutor<MailMessageEntity> {

  /** Counts messages sent or in-flight for an account within a time window for daily quota checks. */
  @Query("""
      select count(m) from MailMessageEntity m
      where lower(m.accountCode) = lower(:accountCode)
        and m.createdAt >= :windowStart
        and m.createdAt < :windowEnd
        and m.status in :statuses
      """)
  long countForDailyQuota(
      @Param("accountCode") String accountCode,
      @Param("windowStart") Instant windowStart,
      @Param("windowEnd") Instant windowEnd,
      @Param("statuses") Collection<String> statuses);
}
