package org.simplepoint.plugin.infra.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.infra.api.entity.InfraAlertRuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JPA repository for infrastructure threshold alert rules with DB-bounded specification paging. */
public interface InfraAlertRuleRepository
    extends JpaRepository<InfraAlertRuleEntity, String>,
        JpaSpecificationExecutor<InfraAlertRuleEntity> {

  /** Looks up any rule (including soft-deleted) by its unique code. */
  Optional<InfraAlertRuleEntity> findByCode(String code);

  /** Looks up an active (non-deleted) alert rule by ID. */
  Optional<InfraAlertRuleEntity> findByIdAndDeletedAtIsNull(String id);

  /** Looks up an active (non-deleted) alert rule by unique code. */
  Optional<InfraAlertRuleEntity> findByCodeAndDeletedAtIsNull(String code);

  /** Lists all enabled non-deleted alert rules in deterministic code order. */
  List<InfraAlertRuleEntity> findByEnabledTrueAndDeletedAtIsNullOrderByCodeAsc();

  /** Returns whether any active alert rule already exists. */
  boolean existsByDeletedAtIsNull();
}
