package org.simplepoint.plugin.dna.federation.service.impl;

import static org.simplepoint.plugin.dna.federation.service.support.FederationServiceSupport.requireValue;
import static org.simplepoint.plugin.dna.federation.service.support.FederationServiceSupport.trimToNull;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.simplepoint.plugin.dna.federation.api.entity.FederationJdbcAccessToken;
import org.simplepoint.plugin.dna.federation.api.repository.FederationJdbcAccessTokenRepository;
import org.simplepoint.plugin.dna.federation.api.service.FederationJdbcAccessTokenService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing hashed personal access tokens for external DNA JDBC driver connections. */
@Service
public class FederationJdbcAccessTokenServiceImpl implements FederationJdbcAccessTokenService {

  private static final String TOKEN_PREFIX = "sp_dna_";
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final FederationJdbcAccessTokenRepository repository;

  /** Creates the JDBC access token service backed by the given repository. */
  public FederationJdbcAccessTokenServiceImpl(
      final FederationJdbcAccessTokenRepository repository) {
    this.repository = repository;
  }

  @Override
  public List<FederationJdbcAccessToken> listTokens(final String userId) {
    String normalized = trimToNull(userId);
    if (isAdministrator()) {
      return normalized != null
          ? repository.findAllActiveByUserId(normalized)
          : repository.findAllActive();
    }
    String principal = currentUserId();
    if (principal == null) {
      return List.of();
    }
    if (normalized != null && !normalized.equals(principal)) {
      throw new IllegalStateException("无权查看其他用户的访问令牌");
    }
    return repository.findAllActiveByUserId(principal);
  }

  @Override
  @Transactional
  public CreatedToken createToken(final CreateTokenRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("令牌创建参数不能为空");
    }
    final String tokenName = requireValue(request.tokenName(), "令牌名称不能为空");
    String principal = currentUserId();
    String requestedUserId = trimToNull(request.userId());
    String userId;
    if (requestedUserId == null) {
      userId = requireValue(principal, "无法识别当前用户 ID");
    } else if (!isAdministrator() && !requestedUserId.equals(principal)) {
      throw new IllegalStateException("无权为其他用户签发访问令牌");
    } else {
      userId = requestedUserId;
    }
    String plainToken = generateRawToken();
    final String prefix = plainToken.substring(0, Math.min(16, plainToken.length())) + "...";
    final String hash = sha256Hex(plainToken);
    Instant now = Instant.now();
    Instant expiresAt = null;
    if (request.expiresInDays() != null && request.expiresInDays() > 0) {
      expiresAt = now.plus(Math.min(request.expiresInDays(), 3650), ChronoUnit.DAYS);
    }

    FederationJdbcAccessToken entity = new FederationJdbcAccessToken();
    entity.setId(UUID.randomUUID().toString());
    entity.setUserId(userId);
    entity.setUserDisplayName(trimToNull(request.userDisplayName()));
    entity.setTokenName(tokenName);
    entity.setTokenPrefix(prefix);
    entity.setTokenHash(hash);
    entity.setCatalogCode(trimToNull(request.catalogCode()));
    entity.setTenantId(trimToNull(request.tenantId()));
    entity.setReadOnly(request.readOnly() == null ? Boolean.TRUE : request.readOnly());
    entity.setEnabled(Boolean.TRUE);
    entity.setExpiresAt(expiresAt);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(currentUserId());
    FederationJdbcAccessToken saved = repository.save(entity);
    return new CreatedToken(
        saved.getId(),
        saved.getUserId(),
        saved.getUserDisplayName(),
        saved.getTokenName(),
        saved.getTokenPrefix(),
        saved.getCatalogCode(),
        saved.getTenantId(),
        Boolean.TRUE.equals(saved.getReadOnly()),
        saved.getExpiresAt(),
        saved.getCreatedAt(),
        plainToken);
  }

  @Override
  @Transactional
  public void revokeToken(final String id) {
    String tokenId = requireValue(id, "令牌 ID 不能为空");
    FederationJdbcAccessToken token =
        repository
            .findActiveById(tokenId)
            .orElseThrow(() -> new IllegalArgumentException("访问令牌不存在: " + tokenId));
    if (!isAdministrator() && !token.getUserId().equals(currentUserId())) {
      throw new IllegalStateException("无权吊销其他用户的访问令牌");
    }
    Instant now = Instant.now();
    token.setEnabled(Boolean.FALSE);
    token.setDeletedAt(now);
    token.setUpdatedAt(now);
    repository.save(token);
  }

  @Override
  @Transactional
  public Optional<FederationJdbcAccessToken> authenticate(final String rawToken) {
    String normalized = trimToNull(rawToken);
    if (normalized == null || !normalized.startsWith(TOKEN_PREFIX)) {
      return Optional.empty();
    }
    Optional<FederationJdbcAccessToken> found = repository.findActiveByTokenHash(sha256Hex(normalized));
    if (found.isEmpty()) {
      return Optional.empty();
    }
    FederationJdbcAccessToken token = found.get();
    if (!isTokenActive(token)) {
      return Optional.empty();
    }
    token.setLastUsedAt(Instant.now());
    repository.save(token);
    return Optional.of(token);
  }

  @Override
  public Optional<FederationJdbcAccessToken> validateActive(final String tokenId) {
    String normalized = trimToNull(tokenId);
    if (normalized == null) {
      return Optional.empty();
    }
    return repository.findActiveById(normalized).filter(FederationJdbcAccessTokenServiceImpl::isTokenActive);
  }

  private static boolean isTokenActive(final FederationJdbcAccessToken token) {
    if (token == null || token.getDeletedAt() != null || !Boolean.TRUE.equals(token.getEnabled())) {
      return false;
    }
    return token.getExpiresAt() == null || Instant.now().isBefore(token.getExpiresAt());
  }

  private static String generateRawToken() {
    byte[] bytes = new byte[24];
    SECURE_RANDOM.nextBytes(bytes);
    return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  static String sha256Hex(final String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }

  private static String currentUserId() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth == null ? null : trimToNull(auth.getName());
  }

  private static boolean isAdministrator() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null
        && auth.getAuthorities().stream()
            .anyMatch(granted -> "ROLE_Administrator".equals(granted.getAuthority()));
  }
}
