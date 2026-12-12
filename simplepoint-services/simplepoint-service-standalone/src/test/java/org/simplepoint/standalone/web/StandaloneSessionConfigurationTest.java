package org.simplepoint.standalone.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.web.http.CookieSerializer;

class StandaloneSessionConfigurationTest {

  @Test
  void emitsSessionCookieByDefaultAndBoundedPersistentCookieOnOptIn() {
    var policy = new BrowserSessionProperties();
    policy.setPersistentIdleTimeout(Duration.ofDays(7));
    policy.setSecureCookie(true);
    var serializer = new StandaloneSessionConfiguration.DynamicMaxAgeCookieSerializer(policy);

    var standardReq = new MockHttpServletRequest("POST", "/login");
    var standardRes = new MockHttpServletResponse();
    serializer.writeCookieValue(
        new CookieSerializer.CookieValue(standardReq, standardRes, "sid-standard"));
    String standardHeader = standardRes.getHeader(HttpHeaders.SET_COOKIE);
    assertThat(standardHeader)
        .contains("SESSION=")
        .contains("HttpOnly")
        .contains("Secure")
        .contains("SameSite=Lax")
        .doesNotContain("Max-Age=");

    var persistentReq = new MockHttpServletRequest("POST", "/login");
    persistentReq.setAttribute(LoginSession.PERSISTENT_COOKIE_MAX_AGE_ATTR, 7 * 86400);
    var persistentRes = new MockHttpServletResponse();
    serializer.writeCookieValue(
        new CookieSerializer.CookieValue(persistentReq, persistentRes, "sid-persistent"));
    // Duplicate call in the same response is deduplicated.
    serializer.writeCookieValue(
        new CookieSerializer.CookieValue(persistentReq, persistentRes, "sid-persistent"));
    assertThat(persistentRes.getHeaders(HttpHeaders.SET_COOKIE)).hasSize(1);
    assertThat(persistentRes.getHeader(HttpHeaders.SET_COOKIE))
        .contains("SESSION=")
        .contains("Max-Age=604800")
        .contains("HttpOnly")
        .contains("Secure")
        .contains("SameSite=Lax");
  }
}
