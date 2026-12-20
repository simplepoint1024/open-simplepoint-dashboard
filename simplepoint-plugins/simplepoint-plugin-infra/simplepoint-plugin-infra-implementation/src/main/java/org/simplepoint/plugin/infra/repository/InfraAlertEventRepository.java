package org.simplepoint.plugin.infra.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.infra.api.entity.InfraAlertEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JPA repository for infrastructure alert events with DB-bounded specification paging. */
public interface InfraAlertEventRepository
    extends JpaRepository<InfraAlertEventEntity, String>,
        JpaSpecificationExecutor<InfraAlertEventEntity> {

  /** Finds active events for a rule whose status matches any of {@code statuses}. */
  List<InfraAlertEventEntity> findByRuleIdAndStatusInOrderByTriggeredAtDesc(
      String ruleId, Collection<String> statuses);

  /** Finds the most recently emitted alert event for a rule. */
  Optional<InfraAlertEventEntity> findTopByRuleIdOrderByTriggeredAtDesc(String ruleId);
}
