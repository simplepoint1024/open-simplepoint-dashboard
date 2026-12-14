package org.simplepoint.standalone.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.security.token.BrowserSessionEvictor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.SessionRepository;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

/**
 * Integrates Spring Session cookie serialization with SimplePoint's bounded persistent-session
 * policy so standalone deployments survive restarts without downgrading cookie security.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(CookieSerializer.class)
@ConditionalOnProperty(
    name = "spring.session.store-type",
    havingValue = "redis",
    matchIfMissing = true)
@EnableRedisHttpSession(
    redisNamespace = "${spring.session.redis.namespace:simplepoint:standalone:sessions}",
    maxInactiveIntervalInSeconds = 7200)
public class StandaloneSessionConfiguration {

  /**
   * Emits HttpOnly/Secure/SameSite=Lax SESSION cookies, applying a bounded Max-Age only when the
   * user opted in to persistent sign-in.
   */
  @Bean
  public CookieSerializer standaloneCookieSerializer(
      final ObjectProvider<BrowserSessionProperties> propertiesProvider) {
    BrowserSessionProperties policy =
        propertiesProvider.getIfAvailable(BrowserSessionProperties::defaults);
    return new DynamicMaxAgeCookieSerializer(policy);
  }

  /** Re-emits the encoded Spring Session cookie using the exact serializer configured above. */
  @Bean
  public LoginSession.CookieWriter standaloneCookieWriter(final CookieSerializer serializer) {
    return (HttpServletRequest request,
        HttpServletResponse response,
        HttpSession session,
        int maxAgeSeconds) -> {
      request.setAttribute(LoginSession.PERSISTENT_COOKIE_MAX_AGE_ATTR, maxAgeSeconds);
      serializer.writeCookieValue(
          new CookieSerializer.CookieValue(request, response, session.getId()));
    };
  }

  /** Physically evicts forcefully terminated browser sessions from Spring Session Redis. */
  @Bean
  public BrowserSessionEvictor standaloneBrowserSessionEvictor(
      final SessionRepository<?> sessionRepository) {
    return sessionRepository::deleteById;
  }

  /** Thread-safe delegate that applies per-request persistent Max-Age without shared mutation. */
  static final class DynamicMaxAgeCookieSerializer implements CookieSerializer {
    private static final String COOKIE_NAME = "SESSION";
    private static final String WRITTEN_MARKER =
        DynamicMaxAgeCookieSerializer.class.getName() + ".written";
    private final BrowserSessionProperties policy;
    private final DefaultCookieSerializer sessionCookieDelegate;

    DynamicMaxAgeCookieSerializer(final BrowserSessionProperties policy) {
      this.policy = policy == null ? BrowserSessionProperties.defaults() : policy;
      this.sessionCookieDelegate = createDelegate(-1);
    }

    @Override
    public void writeCookieValue(final CookieValue cookieValue) {
      HttpServletRequest request = cookieValue.getRequest();
      String raw = cookieValue.getCookieValue();
      if (raw == null || raw.isEmpty()) {
        if (request != null) {
          request.removeAttribute(WRITTEN_MARKER);
        }
        sessionCookieDelegate.writeCookieValue(cookieValue);
        return;
      }
      int maxAge = resolvePersistentMaxAge(request);
      String marker = raw + ":" + maxAge;
      if (request != null && marker.equals(request.getAttribute(WRITTEN_MARKER))) {
        return;
      }
      if (maxAge > 0) {
        createDelegate(maxAge).writeCookieValue(cookieValue);
      } else {
        sessionCookieDelegate.writeCookieValue(cookieValue);
      }
      if (request != null) {
        request.setAttribute(WRITTEN_MARKER, marker);
      }
    }

    @Override
    public List<String> readCookieValues(final HttpServletRequest request) {
      return sessionCookieDelegate.readCookieValues(request);
    }

    private int resolvePersistentMaxAge(final HttpServletRequest request) {
      if (request == null || !policy.isPersistentEnabled()) {
        return -1;
      }
      Object attr = request.getAttribute(LoginSession.PERSISTENT_COOKIE_MAX_AGE_ATTR);
      if (attr instanceof Integer seconds && seconds > 0) {
        return seconds;
      }
      var session = request.getSession(false);
      if (LoginSession.isPersistent(session)) {
        return policy.effectiveIdleTimeoutSeconds(true);
      }
      return -1;
    }

    private DefaultCookieSerializer createDelegate(final int maxAgeSeconds) {
      DefaultCookieSerializer delegate = new DefaultCookieSerializer();
      delegate.setCookieName(COOKIE_NAME);
      delegate.setCookiePath("/");
      delegate.setUseHttpOnlyCookie(true);
      delegate.setUseSecureCookie(policy.isSecureCookie());
      delegate.setSameSite("Lax");
      if (maxAgeSeconds > 0) {
        delegate.setCookieMaxAge(maxAgeSeconds);
      }
      return delegate;
    }
  }
}
