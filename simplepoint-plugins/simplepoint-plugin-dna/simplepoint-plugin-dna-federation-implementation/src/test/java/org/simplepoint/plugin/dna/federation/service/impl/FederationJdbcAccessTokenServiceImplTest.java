package org.simplepoint.plugin.dna.federation.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.dna.federation.api.entity.FederationJdbcAccessToken;
import org.simplepoint.plugin.dna.federation.api.repository.FederationJdbcAccessTokenRepository;
import org.simplepoint.plugin.dna.federation.api.service.FederationJdbcAccessTokenService;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class FederationJdbcAccessTokenServiceImplTest {

  private Map<String, FederationJdbcAccessToken> store;
  private FederationJdbcAccessTokenServiceImpl service;

  @BeforeEach
  void setUp() {
    store = new ConcurrentHashMap<>();
    FederationJdbcAccessTokenRepository repo = mock(FederationJdbcAccessTokenRepository.class);
    when(repo.save(any(FederationJdbcAccessToken.class)))
        .thenAnswer(
            inv -> {
              FederationJdbcAccessToken token = inv.getArgument(0);
              store.put(token.getId(), token);
              return token;
            });
    when(repo.findActiveById(anyString()))
        .thenAnswer(
            inv ->
                Optional.ofNullable(store.get(inv.getArgument(0, String.class)))
                    .filter(t -> t.getDeletedAt() == null));
    when(repo.findActiveByTokenHash(anyString()))
        .thenAnswer(
            inv -> {
              String hash = inv.getArgument(0, String.class);
              return store.values().stream()
                  .filter(t -> t.getDeletedAt() == null && hash.equals(t.getTokenHash()))
                  .findFirst();
            });
    when(repo.findAllActiveByUserId(anyString()))
        .thenAnswer(
            inv -> {
              String uid = inv.getArgument(0, String.class);
              return store.values().stream()
                  .filter(t -> t.getDeletedAt() == null && uid.equals(t.getUserId()))
                  .toList();
            });
    when(repo.findAllActive())
        .thenAnswer(
            inv -> store.values().stream().filter(t -> t.getDeletedAt() == null).toList());
    service = new FederationJdbcAccessTokenServiceImpl(repo);
  }

  @AfterEach
  void clearSecurity() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void createAuthenticateAndRevokeTokenShouldUseSha256Hash() {
    authenticateAs("user-1", "ROLE_User");

    FederationJdbcAccessTokenService.CreatedToken created =
        service.createToken(
            new FederationJdbcAccessTokenService.CreateTokenRequest(
                null, "Alice", "BI ReadOnly", "hr_cat", "tenant-1", true, 30));

    assertTrue(created.plainToken().startsWith("sp_dna_"));
    assertEquals("user-1", created.userId());
    assertTrue(created.readOnly());
    FederationJdbcAccessToken stored = store.get(created.id());
    assertNotNull(stored);
    assertNotEquals(created.plainToken(), stored.getTokenHash());
    assertEquals(64, stored.getTokenHash().length());

    Optional<FederationJdbcAccessToken> authed = service.authenticate(created.plainToken());
    assertTrue(authed.isPresent());
    assertNotNull(authed.get().getLastUsedAt());
    assertTrue(service.validateActive(created.id()).isPresent());

    service.revokeToken(created.id());
    assertTrue(service.authenticate(created.plainToken()).isEmpty());
    assertTrue(service.validateActive(created.id()).isEmpty());
  }

  @Test
  void expiredTokenShouldBeRejected() {
    authenticateAs("user-1", "ROLE_User");

    FederationJdbcAccessTokenService.CreatedToken created =
        service.createToken(
            new FederationJdbcAccessTokenService.CreateTokenRequest(
                null, "Alice", "Temp", null, null, true, 1));
    store.get(created.id()).setExpiresAt(Instant.now().minus(1, ChronoUnit.MINUTES));

    assertTrue(service.authenticate(created.plainToken()).isEmpty());
    assertTrue(service.validateActive(created.id()).isEmpty());
  }

  @Test
  void nonAdminShouldNotListCreateOrRevokeOtherUsersTokens() {
    authenticateAs("user-1", "ROLE_User");

    final FederationJdbcAccessTokenService.CreatedToken user1Token =
        service.createToken(
            new FederationJdbcAccessTokenService.CreateTokenRequest(
                null, "User 1", "My Token", null, null, true, null));

    authenticateAs("user-2", "ROLE_User");
    assertThrows(IllegalStateException.class, () -> service.listTokens("user-1"));
    assertThrows(
        IllegalStateException.class,
        () ->
            service.createToken(
                new FederationJdbcAccessTokenService.CreateTokenRequest(
                    "user-1", "User 1", "Hijack", null, null, false, null)));
    assertThrows(IllegalStateException.class, () -> service.revokeToken(user1Token.id()));
    assertTrue(service.listTokens(null).isEmpty());

    authenticateAs("admin", "ROLE_Administrator");
    assertEquals(1, service.listTokens(null).size());
    service.revokeToken(user1Token.id());
    assertFalse(service.validateActive(user1Token.id()).isPresent());
  }

  private static void authenticateAs(final String userId, final String role) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                userId, "N/A", List.of(new SimpleGrantedAuthority(role))));
  }
}
