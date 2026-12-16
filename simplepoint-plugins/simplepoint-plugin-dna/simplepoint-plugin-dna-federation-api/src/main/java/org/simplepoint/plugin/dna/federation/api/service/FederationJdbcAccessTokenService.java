package org.simplepoint.plugin.dna.federation.api.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.dna.federation.api.entity.FederationJdbcAccessToken;

/** Manages personal access tokens for external DNA JDBC driver connections. */
public interface FederationJdbcAccessTokenService {

  /** Lists active JDBC access tokens (all for Administrator when userId is null, otherwise scoped). */
  List<FederationJdbcAccessToken> listTokens(String userId);

  /** Creates a new JDBC access token and returns the record along with the one-time raw token. */
  CreatedToken createToken(CreateTokenRequest request);

  /** Revokes and disables an existing JDBC access token. */
  void revokeToken(String id);

  /** Authenticates a raw JDBC token string, returning the active non-expired token record. */
  Optional<FederationJdbcAccessToken> authenticate(String rawToken);

  /** Verifies that a previously authenticated token ID is still active and non-expired. */
  Optional<FederationJdbcAccessToken> validateActive(String tokenId);

  /** Token creation request payload. */
  record CreateTokenRequest(
      String userId,
      String userDisplayName,
      String tokenName,
      String catalogCode,
      String tenantId,
      Boolean readOnly,
      Integer expiresInDays) {}

  /** Created token view containing the one-time plaintext token. */
  record CreatedToken(
      String id,
      String userId,
      String userDisplayName,
      String tokenName,
      String tokenPrefix,
      String catalogCode,
      String tenantId,
      boolean readOnly,
      Instant expiresAt,
      Instant createdAt,
      String plainToken) {}
}
