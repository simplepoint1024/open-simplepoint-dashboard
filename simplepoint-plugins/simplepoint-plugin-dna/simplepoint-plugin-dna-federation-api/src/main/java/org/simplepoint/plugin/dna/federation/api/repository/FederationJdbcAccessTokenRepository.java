package org.simplepoint.plugin.dna.federation.api.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.dna.federation.api.entity.FederationJdbcAccessToken;

/** Repository for DNA JDBC personal access tokens. */
public interface FederationJdbcAccessTokenRepository
    extends BaseRepository<FederationJdbcAccessToken, String> {

  /** Finds a non-deleted JDBC access token by its identifier. */
  Optional<FederationJdbcAccessToken> findActiveById(String id);

  /** Finds a non-deleted JDBC access token by its SHA-256 token hash. */
  Optional<FederationJdbcAccessToken> findActiveByTokenHash(String tokenHash);

  /** Lists all non-deleted JDBC access tokens belonging to the given user. */
  List<FederationJdbcAccessToken> findAllActiveByUserId(String userId);

  /** Lists all non-deleted JDBC access tokens across users. */
  List<FederationJdbcAccessToken> findAllActive();
}
