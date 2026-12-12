package org.simplepoint.cloud.oauth.server.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.security.entity.User;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LoginSessionTest {

  @Test
  void standardLoginUsesConfiguredIdleAndAbsolutePolicyWithoutPersistentCookie() {
    var policy = new BrowserSessionProperties();
    policy.setIdleTimeout(Duration.ofHours(3));
    policy.setAbsoluteTimeout(Duration.ofHours(24));

    var request = new MockHttpServletRequest("POST", "/login");
    var response = new MockHttpServletResponse();
    LoginSession.save(request, response, LoginSession.authenticated(sampleUser()), false, policy, null);

    var session = request.getSession(false);
    assertThat(session).isNotNull();
    assertThat(session.getMaxInactiveInterval()).isEqualTo(10800);
    assertThat(LoginSession.isPersistent(session)).isFalse();
    assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    assertThat(LoginSession.isWithinAbsoluteLifetime(session, Instant.now().plus(Duration.ofHours(23)), policy))
        .isTrue();
    assertThat(LoginSession.isWithinAbsoluteLifetime(session, Instant.now().plus(Duration.ofHours(25)), policy))
        .isFalse();
  }

  @Test
  void persistentLoginAppliesSlidingIdleAbsolutePolicyAndCookieRefresh() {
    var policy = new BrowserSessionProperties();
    policy.setPersistentIdleTimeout(Duration.ofDays(7));
    policy.setPersistentAbsoluteTimeout(Duration.ofDays(30));
    policy.setCookieRefreshInterval(Duration.ofHours(1));

    var request = new MockHttpServletRequest("POST", "/login");
    var response = new MockHttpServletResponse();
    var writtenMaxAge = new AtomicInteger();
    LoginSession.CookieWriter writer =
        (req, res, session, maxAgeSeconds) -> writtenMaxAge.set(maxAgeSeconds);

    LoginSession.save(request, response, LoginSession.authenticated(sampleUser()), true, policy, writer);

    var session = request.getSession(false);
    assertThat(session).isNotNull();
    assertThat(LoginSession.isPersistent(session)).isTrue();
    assertThat(session.getMaxInactiveInterval()).isEqualTo(7 * 86400);
    assertThat(writtenMaxAge.get()).isEqualTo(7 * 86400);

    // Within cookieRefreshInterval: no duplicate Set-Cookie emission.
    writtenMaxAge.set(0);
    LoginSession.maybeRefreshPersistentCookie(
        request, response, session, Instant.now().plus(Duration.ofMinutes(20)), policy, writer);
    assertThat(writtenMaxAge.get()).isZero();

    // After cookieRefreshInterval: slides Max-Age forward without exceeding absolute ceiling.
    LoginSession.maybeRefreshPersistentCookie(
        request, response, session, Instant.now().plus(Duration.ofDays(28)), policy, writer);
    assertThat(writtenMaxAge.get()).isPositive().isLessThanOrEqualTo(2 * 86400);
  }

  @Test
  void persistentOptInIgnoredWhenDisabledByPolicy() {
    var policy = new BrowserSessionProperties();
    policy.setPersistentEnabled(false);
    policy.setIdleTimeout(Duration.ofHours(2));

    var request = new MockHttpServletRequest("POST", "/login");
    var response = new MockHttpServletResponse();
    LoginSession.save(request, response, LoginSession.authenticated(sampleUser()), true, policy, null);

    var session = request.getSession(false);
    assertThat(session).isNotNull();
    assertThat(LoginSession.isPersistent(session)).isFalse();
    assertThat(session.getMaxInactiveInterval()).isEqualTo(7200);
    assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
  }

  private static User sampleUser() {
    User user = new User();
    user.setId("u-1");
    user.setEmail("alice@example.test");
    user.setAuthorizationVersion(1L);
    return user;
  }
}
