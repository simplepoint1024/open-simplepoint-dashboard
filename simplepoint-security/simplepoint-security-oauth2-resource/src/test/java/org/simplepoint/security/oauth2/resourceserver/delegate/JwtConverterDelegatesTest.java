package org.simplepoint.security.oauth2.resourceserver.delegate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.security.token.TokenRevocationService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;

class JwtConverterDelegatesTest {

  @Test
  void authenticationConverterValidatesAudienceRevocationAndSupportsBlankAudienceAndAndThen() {
    var revocations = mock(TokenRevocationService.class);
    when(revocations.isRevoked("jti-revoked")).thenReturn(true);
    when(revocations.isRevoked("jti-active")).thenReturn(false);

    // Blank requiredAudience permits tokens regardless of aud claim; missing jti skips revocation.
    var permissive = new JwtAuthenticationConverterDelegate(claims -> List.of(), revocations, " ");
    Jwt noAudNoJti =
        Jwt.withTokenValue("tok-1")
            .header("alg", "RS256")
            .subject("alice")
            .claim("scope", "read")
            .build();
    var auth = permissive.convert(noAudNoJti);
    assertThat(auth.getName()).isEqualTo("alice");
    assertThat(auth.getAuthorities()).extracting("authority").contains("SCOPE_read");
    verifyNoInteractions(revocations);

    // Explicit audience + active jti succeeds; wrong audience or revoked jti fails closed.
    var strict =
        new JwtAuthenticationConverterDelegate(
            claims -> List.of(new SimpleGrantedAuthority("custom.perm")),
            revocations,
            "simplepoint-api");
    Jwt validJwt =
        Jwt.withTokenValue("tok-2")
            .header("alg", "RS256")
            .subject("bob")
            .claim("aud", List.of("simplepoint-api"))
            .claim("jti", "jti-active")
            .claim("scope", "write")
            .build();
    var validAuth = strict.convert(validJwt);
    assertThat(validAuth.getAuthorities())
        .extracting("authority")
        .contains("SCOPE_write", "custom.perm");

    Jwt wrongAudience =
        Jwt.withTokenValue("tok-3")
            .header("alg", "RS256")
            .subject("bob")
            .claim("aud", List.of("other-api"))
            .build();
    assertThatThrownBy(() -> strict.convert(wrongAudience))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .hasMessageContaining("audience");

    Jwt revokedJwt =
        Jwt.withTokenValue("tok-4")
            .header("alg", "RS256")
            .subject("bob")
            .claim("aud", List.of("simplepoint-api"))
            .claim("jti", "jti-revoked")
            .build();
    assertThatThrownBy(() -> strict.convert(revokedJwt))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .hasMessageContaining("revoked");

    // andThen composes downstream conversion while still enforcing audience and revocation checks.
    var subjectExtractor = strict.andThen(token -> token.getName());
    assertThat(subjectExtractor.convert(validJwt)).isEqualTo("bob");
    assertThatThrownBy(() -> subjectExtractor.convert(wrongAudience))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .hasMessageContaining("audience");
    assertThatThrownBy(() -> subjectExtractor.convert(revokedJwt))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .hasMessageContaining("revoked");
  }

  @Test
  void grantedAuthoritiesConverterHandlesNullAndNonNullCustomLoaders() {
    Jwt jwt =
        Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("u1")
            .claim("scope", "openid profile")
            .build();

    var withoutLoader = new JwtGrantedAuthoritiesConverterDelegate(null);
    assertThat(withoutLoader.convert(jwt))
        .extracting("authority")
        .containsExactlyInAnyOrder("SCOPE_openid", "SCOPE_profile");

    var withLoader =
        new JwtGrantedAuthoritiesConverterDelegate(
            claims -> List.of(new SimpleGrantedAuthority("extra:" + claims.get("sub"))));
    assertThat(withLoader.convert(jwt))
        .extracting("authority")
        .containsExactlyInAnyOrder("SCOPE_openid", "SCOPE_profile", "extra:u1");
  }
}
