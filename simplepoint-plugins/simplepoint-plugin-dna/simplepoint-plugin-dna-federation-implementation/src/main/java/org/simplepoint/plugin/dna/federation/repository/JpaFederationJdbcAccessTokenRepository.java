package org.simplepoint.plugin.dna.federation.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.dna.federation.api.entity.FederationJdbcAccessToken;
import org.simplepoint.plugin.dna.federation.api.repository.FederationJdbcAccessTokenRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** JPA repository for DNA JDBC personal access tokens. */
@Repository
public interface JpaFederationJdbcAccessTokenRepository
    extends BaseRepository<FederationJdbcAccessToken, String>,
        FederationJdbcAccessTokenRepository {

  @Override
  @Query("select t from FederationJdbcAccessToken t where t.id = :id and t.deletedAt is null")
  Optional<FederationJdbcAccessToken> findActiveById(@Param("id") String id);

  @Override
  @Query(
      "select t from FederationJdbcAccessToken t where t.tokenHash = :tokenHash and t.deletedAt is null")
  Optional<FederationJdbcAccessToken> findActiveByTokenHash(@Param("tokenHash") String tokenHash);

  @Override
  @Query(
      "select t from FederationJdbcAccessToken t where t.userId = :userId and t.deletedAt is null"
          + " order by t.createdAt desc")
  List<FederationJdbcAccessToken> findAllActiveByUserId(@Param("userId") String userId);

  @Override
  @Query("select t from FederationJdbcAccessToken t where t.deletedAt is null order by t.createdAt desc")
  List<FederationJdbcAccessToken> findAllActive();
}
