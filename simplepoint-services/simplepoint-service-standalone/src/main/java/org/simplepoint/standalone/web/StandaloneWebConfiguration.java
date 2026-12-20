package org.simplepoint.standalone.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.simplepoint.cloud.oauth.server.browser.BrowserSessionIdentityFilter;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.security.token.BrowserSessionRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.ShallowEtagHeaderFilter;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Host-owned frontend infrastructure; module controllers and protocol paths retain their owners. */
@Configuration(proxyBeanMethods = false)
public class StandaloneWebConfiguration {
  /** Public immutable UI assets do not authenticate with the browser cookie. */
  @Bean
  @Order(30)
  public SecurityFilterChain standaloneAssets(HttpSecurity http) throws Exception {
    var paths =
        new ArrayList<String>(
            List.of("/assets/**", "/favicon.ico", "/manifest.webmanifest", "/svg.svg"));
    for (String mount : packagedFrontendMounts()) {
      paths.add(mount + "**");
    }
    String[] matchers = paths.toArray(String[]::new);
    return http.securityMatcher(matchers)
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            requests ->
                requests
                    .requestMatchers(HttpMethod.GET, matchers)
                    .permitAll()
                    .requestMatchers(HttpMethod.HEAD, matchers)
                    .permitAll()
                    .anyRequest()
                    .denyAll())
        .build();
  }

  /**
   * Configures explicit HTTP cache semantics for packaged static assets so content-hashed chunks
   * stay immutable, icons do not re-download on route transitions, and federation manifests support
   * conditional revalidation instead of forcing no-store.
   */
  @Bean
  public WebMvcConfigurer standaloneStaticResourceCaching() throws IOException {
    List<String> mounts = packagedFrontendMounts();
    return new WebMvcConfigurer() {
      @Override
      public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry
            .addResourceHandler("/favicon.ico", "/manifest.webmanifest", "/svg.svg")
            .addResourceLocations("classpath:/static/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic());
        registry
            .addResourceHandler("/assets/**")
            .addResourceLocations("classpath:/static/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable());
        for (String mount : mounts) {
          String staticLocation = "classpath:/static" + mount;
          // Use a wildcard filename pattern so Spring MVC extracts "mf-manifest.json" within the
          // pattern and resolves classpath:/static/{remote}/mf/mf-manifest.json properly.
          registry
              .addResourceHandler(mount + "*.json")
              .addResourceLocations(staticLocation)
              .setCacheControl(CacheControl.noCache());
          registry
              .addResourceHandler(mount + "**")
              .addResourceLocations(staticLocation)
              .setCacheControl(
                  CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable());
        }
      }
    };
  }

  /**
   * Adds ETag support only to unhashed federation manifests so repeat loads receive 304 without
   * risking stale module entries after a deployment.
   */
  @Bean
  public FilterRegistrationBean<ShallowEtagHeaderFilter> federationManifestEtagFilter()
      throws IOException {
    var registration = new FilterRegistrationBean<>(new ShallowEtagHeaderFilter());
    List<String> manifestUrls =
        packagedFrontendMounts().stream().map(mount -> mount + "mf-manifest.json").toList();
    registration.setUrlPatterns(manifestUrls);
    registration.setName("federationManifestEtagFilter");
    return registration;
  }

  /** The shell uses the same completed and revalidated identity as business requests. */
  @Bean
  @Order(31)
  @ConditionalOnProperty(
      name = "simplepoint.security.browser.enabled",
      havingValue = "true",
      matchIfMissing = true)
  public SecurityFilterChain standaloneDocument(
      final HttpSecurity http,
      final UserManagementService users,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider,
      final ObjectProvider<LoginSession.CookieWriter> cookieWriterProvider,
      final ObjectProvider<BrowserSessionRegistry> browserSessionRegistryProvider)
      throws Exception {
    var entry =
        new org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint(
            "/login");
    return http.securityMatcher("/", "/index.html")
        .addFilterBefore(
            new BrowserSessionIdentityFilter(
                users,
                Clock.systemUTC(),
                entry,
                sessionPropertiesProvider.getIfAvailable(BrowserSessionProperties::defaults),
                cookieWriterProvider.getIfAvailable(),
                browserSessionRegistryProvider == null
                    ? null
                    : browserSessionRegistryProvider.getIfAvailable()),
            AuthorizationFilter.class)
        .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
        .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entry))
        .build();
  }

  private List<String> packagedFrontendMounts() throws IOException {
    var indexes =
        Collections.list(
            getClass().getClassLoader().getResources("META-INF/simplepoint/frontend.imports"));
    if (indexes.size() != 1) {
      throw new IllegalStateException("Exactly one packaged frontend index is required");
    }
    var mounts = new ArrayList<String>();
    try (var input = indexes.getFirst().openStream()) {
      new String(input.readAllBytes(), StandardCharsets.UTF_8)
          .lines()
          .filter(path -> !path.isBlank())
          .forEach(
              path -> {
                if (!path.matches("/[a-z][a-z0-9-]*/mf/")) {
                  throw new IllegalStateException("Invalid packaged frontend mount");
                }
                mounts.add(path);
              });
    }
    return List.copyOf(mounts);
  }
}
