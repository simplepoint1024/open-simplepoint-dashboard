package org.simplepoint.plugin.infra.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.infra.api.entity.InfraProviderConfigEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for extensible middleware provider connection configurations. */
public interface InfraProviderConfigRepository
    extends JpaRepository<InfraProviderConfigEntity, String> {

  /** Looks up a middleware provider configuration by its unique code. */
  Optional<InfraProviderConfigEntity> findByCode(String code);

  /** Lists all providers in a category ordered with the default provider first. */
  List<InfraProviderConfigEntity> findByCategoryOrderByDefaultProviderDescNameAsc(String category);

  /** Lists enabled providers in a category ordered with the default provider first. */
  List<InfraProviderConfigEntity> findByCategoryAndEnabledTrueOrderByDefaultProviderDescNameAsc(
      String category);

  /** Returns whether any provider configuration already exists for the given category. */
  boolean existsByCategory(String category);
}
