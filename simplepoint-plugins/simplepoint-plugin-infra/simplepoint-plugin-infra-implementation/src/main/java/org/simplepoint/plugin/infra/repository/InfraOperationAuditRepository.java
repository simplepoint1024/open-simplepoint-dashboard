package org.simplepoint.plugin.infra.repository;

import java.util.List;
import org.simplepoint.plugin.infra.api.entity.InfraOperationAuditEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for durable infrastructure operational audit logs. */
public interface InfraOperationAuditRepository
    extends JpaRepository<InfraOperationAuditEntity, String> {

  /** Lists the most recent infrastructure operational audit records. */
  List<InfraOperationAuditEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
