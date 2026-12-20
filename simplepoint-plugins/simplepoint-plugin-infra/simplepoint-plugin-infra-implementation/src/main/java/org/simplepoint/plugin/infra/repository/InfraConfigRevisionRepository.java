package org.simplepoint.plugin.infra.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.infra.api.entity.InfraConfigRevisionEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for immutable versioned configuration center revisions. */
public interface InfraConfigRevisionRepository
    extends JpaRepository<InfraConfigRevisionEntity, String> {

  /** Lists all revisions for a config item descending by version number. */
  List<InfraConfigRevisionEntity>
      findByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
          String providerCode, String namespaceName, String groupName, String dataId);

  /** Loads the newest revision for a config item, if present. */
  Optional<InfraConfigRevisionEntity>
      findTopByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
          String providerCode, String namespaceName, String groupName, String dataId);

  /** Loads a specific historical version of a config item. */
  Optional<InfraConfigRevisionEntity>
      findByProviderCodeAndNamespaceNameAndGroupNameAndDataIdAndVersionNo(
          String providerCode,
          String namespaceName,
          String groupName,
          String dataId,
          long versionNo);

  /** Loads the latest revision per key under the specified config center provider. */
  @Query(
      "select r from InfraConfigRevisionEntity r where r.providerCode = :providerCode "
          + "and r.versionNo = (select max(r2.versionNo) from InfraConfigRevisionEntity r2 "
          + "where r2.providerCode = r.providerCode and r2.namespaceName = r.namespaceName "
          + "and r2.groupName = r.groupName and r2.dataId = r.dataId) "
          + "order by r.namespaceName asc, r.groupName asc, r.dataId asc")
  List<InfraConfigRevisionEntity> findLatestRevisionsByProvider(
      @Param("providerCode") String providerCode);

  /** Lists the most recent configuration revisions across all providers. */
  List<InfraConfigRevisionEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
