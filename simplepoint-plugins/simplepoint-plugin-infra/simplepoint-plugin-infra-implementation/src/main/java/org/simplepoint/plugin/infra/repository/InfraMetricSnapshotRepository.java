package org.simplepoint.plugin.infra.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.infra.api.entity.InfraMetricSnapshotEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for periodic infrastructure time-series metric snapshots. */
public interface InfraMetricSnapshotRepository
    extends JpaRepository<InfraMetricSnapshotEntity, String> {

  /** Returns the most recently captured metric snapshot, if any. */
  Optional<InfraMetricSnapshotEntity> findTopByOrderByCapturedAtDesc();

  /** Returns bounded snapshots captured at or after {@code since}, newest first. */
  List<InfraMetricSnapshotEntity> findByCapturedAtGreaterThanEqualOrderByCapturedAtDesc(
      Instant since, Pageable pageable);

  /** Prunes metric snapshots older than the retention cutoff timestamp. */
  @Modifying
  @Query("delete from InfraMetricSnapshotEntity s where s.capturedAt < :cutoff")
  int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
