package org.simplepoint.security.oauth2.resourceserver.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.oauth2.sdk.GeneralException;
import com.nimbusds.oauth2.sdk.id.Issuer;
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import org.simplepoint.cache.CacheService;
import org.simplepoint.core.AuthorizationGrantedAuthorityLoader;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.security.context.AuthorizationContextResolver;
import org.simplepoint.security.context.AuthorizationContextService;
import org.simplepoint.security.oauth2.resourceserver.AuthorizationContextFilter;
import org.simplepoint.security.oauth2.resourceserver.delegate.JwtAuthenticationConverterDelegate;
import org.simplepoint.security.oauth2.resourceserver.scope.ClasspathResourceScopeRegistry;
import org.simplepoint.security.oauth2.resourceserver.scope.ResourceScopeHandlerInterceptor;
import org.simplepoint.security.token.BrowserSessionRegistry;
import org.simplepoint.security.token.ExternalIdentityLinkTicketStore;
import org.simplepoint.security.token.QrLoginTicketStore;
import org.simplepoint.security.token.TokenRevocationService;
import org.simplepoint.security.token.VerificationCodeStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.handler.MappedInterceptor;

/** Auto-configuration for the resource server. 资源服务器的自动配置类 */
@AutoConfiguration
public class ResourceServerAutoConfiguration {

  /** Loads the local service's resource-scope declarations for request interception. */
  @Bean
  @ConditionalOnMissingBean
  public ClasspathResourceScopeRegistry classpathResourceScopeRegistry(
      final ObjectMapper objectMapper,
      org.springframework.beans.factory.ObjectProvider<
              org.simplepoint.platform.composition.ModulePlan>
          modules,
      org.springframework.core.io.ResourceLoader resources)
      throws IOException {
    return new ClasspathResourceScopeRegistry(
        objectMapper, modules.getIfAvailable(), resources.getClassLoader());
  }

  /** Registers scope enforcement after handler mapping and before controller invocation. */
  @Bean
  public org.simplepoint.core.permission.ResourcePermissionCatalog resourcePermissionCatalog(
      org.springframework.beans.factory.ObjectProvider<
              org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping>
          mappings,
      ClasspathResourceScopeRegistry scopes) {
    return new org.simplepoint.security.oauth2.resourceserver.scope
        .StandardResourcePermissionCatalog(mappings, scopes);
  }

  /** Applies to every handler mapping, including dynamically registered plugin controllers. */
  @Bean
  public MappedInterceptor resourceScopeInterceptor(
      final ClasspathResourceScopeRegistry scopeRegistry) {
    return new MappedInterceptor(null, new ResourceScopeHandlerInterceptor(scopeRegistry));
  }

  /**
   * Configures the security filter chain for the application, enforcing authentication for all
   * requests and enabling OAuth2 resource server with JWT authentication.
   *
   * <p>This bean defines a security filter that ensures all incoming requests are authenticated and
   * utilizes OAuth2 JWT tokens for identity verification.
   *
   * @return a fully configured {@link SecurityFilterChain} instance
   * @throws Exception if an error occurs during the security configuration process
   */
  @Bean
  @ConditionalOnMissingBean
  public TokenRevocationService tokenRevocationService(final CacheService cacheService) {
    return new TokenRevocationService(cacheService);
  }

  /** Shared registry tracking active and revoked browser sessions across deployments. */
  @Bean
  @ConditionalOnMissingBean
  public BrowserSessionRegistry browserSessionRegistry(final CacheService cacheService) {
    return new BrowserSessionRegistry(cacheService);
  }

  /** Single-use handoff ticket store bridging Bearer APIs into browser external-account linking. */
  @Bean
  @ConditionalOnMissingBean
  public ExternalIdentityLinkTicketStore externalIdentityLinkTicketStore(
      final CacheService cacheService) {
    return new ExternalIdentityLinkTicketStore(cacheService);
  }

  /** Shared QR-code login ticket store coordinating browser login pages and mobile confirmation. */
  @Bean
  @ConditionalOnMissingBean
  public QrLoginTicketStore qrLoginTicketStore(final CacheService cacheService) {
    return new QrLoginTicketStore(cacheService);
  }

  /** Shared single-use verification code store for email/phone OTP flows. */
  @Bean
  @ConditionalOnMissingBean
  public VerificationCodeStore verificationCodeStore(final CacheService cacheService) {
    return new VerificationCodeStore(cacheService);
  }

  /**
   * @ Bean.
   */
  @Bean
  public SecurityFilterChain securityWebFilterChain(
      HttpSecurity http,
      AuthorizationGrantedAuthorityLoader authorizationGrantedAuthorityLoader,
      org.springframework.beans.factory.ObjectProvider<AuthorizationContextResolver> legacyResolver,
      org.springframework.beans.factory.ObjectProvider<
              org.simplepoint.security.oauth2.resourceserver.composition
                  .ModuleAuthorizationContexts>
          modularContexts,
      TokenRevocationService tokenRevocationService,
      Environment environment)
      throws Exception {
    http.csrf(AbstractHttpConfigurer::disable);
    // Browser sessions require their own CSRF-protected adapter. They must not authenticate
    // this stateless API boundary merely because authorization now shares the same JVM.
    http.sessionManagement(
        session ->
            session.sessionCreationPolicy(
                org.springframework.security.config.http.SessionCreationPolicy.STATELESS));
    final String serviceRouterMode =
        environment.getProperty("simplepoint.service-router.internal-auth.mode", "shared-token");
    final String serviceRouterToken =
        environment.getProperty("simplepoint.service-router.internal-auth.token");
    final String serviceRouterHeaderName =
        environment.getProperty(
            "simplepoint.service-router.internal-auth.header-name",
            "X-SimplePoint-Service-Router-Token");
    final String serviceRouterExposePath =
        environment.getProperty(
            "simplepoint.service-router.provider.expose-path",
            "/_simplepoint/service-router/invoke");
    final String serviceRouterRequiredAuthority =
        environment.getProperty(
            "simplepoint.service-router.internal-auth.oauth2.required-authority",
            "SCOPE_service-router.invoke");
    var modular = modularContexts.getIfAvailable();
    http.addFilterAfter(
        modular != null
            ? modular.filter()
            : new AuthorizationContextFilter(legacyResolver.getObject(), serviceRouterExposePath),
        BearerTokenAuthenticationFilter.class);
    return http.authorizeHttpRequests(
            request -> {
              request
                  .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR)
                  .permitAll()
                  .requestMatchers(
                      "/actuator/**",
                      "/static/**",
                      "/mf/**",
                      "/*/mf/**",
                      "/v3/api-docs/**",
                      "/*/v3/api-docs/**",
                      "/swagger-ui/**",
                      "/error",
                      "/css/**",
                      "/js/**",
                      "/images/**",
                      "/.well-known/oauth-protected-resource",
                      "/.well-known/oauth-protected-resource/**",
                      "/.well-known/simplepoint-mobile")
                  .permitAll();
              if ("oauth2".equalsIgnoreCase(serviceRouterMode)) {
                request
                    .requestMatchers(new ServiceRouterPathRequestMatcher(serviceRouterExposePath))
                    .access(
                        (authentication, context) -> {
                          var caller = authentication.get();
                          return new AuthorizationDecision(
                              ServiceClientIdentity.authenticatedClientId(caller).isPresent()
                                  && caller.getAuthorities().stream()
                                      .anyMatch(
                                          authority ->
                                              serviceRouterRequiredAuthority.equals(
                                                  authority.getAuthority())));
                        });
              } else if ("shared-token".equalsIgnoreCase(serviceRouterMode)
                  && StringUtils.hasText(serviceRouterToken)) {
                request
                    .requestMatchers(
                        new ServiceRouterInternalRequestMatcher(
                            serviceRouterExposePath, serviceRouterHeaderName, serviceRouterToken))
                    .permitAll();
              }
              // A mismatched/missing internal token must never fall through to ordinary login.
              // This also fails closed for missing or misspelled internal authentication modes.
              request
                  .requestMatchers(new ServiceRouterPathRequestMatcher(serviceRouterExposePath))
                  .denyAll();
              request.anyRequest().authenticated();
            })
        .oauth2ResourceServer(
            configurer -> {
              String metadataUri =
                  environment.getProperty(
                      "simplepoint.security.oauth2.protected-resource-metadata-uri");
              if (StringUtils.hasText(metadataUri)) {
                configurer.authenticationEntryPoint(
                    (request, response, exception) -> {
                      response.setStatus(401);
                      response.setHeader(
                          "WWW-Authenticate",
                          "Bearer resource_metadata=\"" + metadataUri.replace("\"", "") + "\"");
                    });
              }
              String protectedResourceUri =
                  environment.getProperty("simplepoint.security.oauth2.protected-resource-uri");
              if (StringUtils.hasText(protectedResourceUri)) {
                configurer.protectedResourceMetadata(
                    metadata ->
                        metadata.protectedResourceMetadataCustomizer(
                            builder -> {
                              builder.resource(protectedResourceUri.trim());
                              String authorizationServer =
                                  environment.getProperty(
                                      "simplepoint.security.oauth2.authorization-server-uri");
                              if (StringUtils.hasText(authorizationServer)) {
                                builder.authorizationServer(authorizationServer.trim());
                              }
                              String scopes =
                                  environment.getProperty(
                                      "simplepoint.security.oauth2.protected-resource-scopes");
                              if (StringUtils.hasText(scopes)) {
                                Arrays.stream(scopes.split("[,\\s]+"))
                                    .filter(StringUtils::hasText)
                                    .forEach(builder::scope);
                              }
                              String resourceName =
                                  environment.getProperty(
                                      "simplepoint.security.oauth2.protected-resource-name");
                              if (StringUtils.hasText(resourceName)) {
                                builder.resourceName(resourceName.trim());
                              }
                              String documentation =
                                  environment.getProperty(
                                      "simplepoint.security.oauth2.protected-resource-documentation");
                              if (StringUtils.hasText(documentation)) {
                                builder.claim("resource_documentation", documentation.trim());
                              }
                              builder.tlsClientCertificateBoundAccessTokens(false);
                            }));
              }
              configurer.jwt(
                  jwtConfigurer ->
                      jwtConfigurer.jwtAuthenticationConverter(
                          new JwtAuthenticationConverterDelegate(
                              authorizationGrantedAuthorityLoader,
                              tokenRevocationService,
                              environment.getProperty(
                                  "simplepoint.security.oauth2.token.audience",
                                  "simplepoint-api"))));
            })
        .build();
  }

  /**
   * Module-bound clients are supplied by the framework initializer, never a shared host account.
   */
  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnBean(
      org.simplepoint.platform.composition.ModulePlan.class)
  public org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationContexts
      moduleAuthorizationContexts(
          org.simplepoint.platform.composition.ModulePlan modules,
          CacheService cache,
          Environment environment) {
    return new org.simplepoint.security.oauth2.resourceserver.composition
        .ModuleAuthorizationContexts(
        modules,
        cache,
        environment.getProperty(
            "simplepoint.service-router.provider.expose-path",
            "/_simplepoint/service-router/invoke"));
  }

  record ServiceRouterPathRequestMatcher(String exposePath) implements RequestMatcher {

    @Override
    public boolean matches(final HttpServletRequest request) {
      return HttpMethod.POST.matches(request.getMethod()) && matchesPath(request, exposePath);
    }
  }

  record ServiceRouterInternalRequestMatcher(String exposePath, String headerName, String token)
      implements RequestMatcher {

    @Override
    public boolean matches(final HttpServletRequest request) {
      if (!HttpMethod.POST.matches(request.getMethod())) {
        return false;
      }
      if (!matchesPath(request, exposePath)) {
        return false;
      }
      String providedToken = request.getHeader(headerName);
      return StringUtils.hasText(providedToken) && constantTimeEquals(providedToken, token);
    }

    private boolean constantTimeEquals(final String left, final String right) {
      return MessageDigest.isEqual(
          left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
  }

  private static boolean matchesPath(final HttpServletRequest request, final String exposePath) {
    String servletPath = request.getServletPath();
    String requestUri = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (exposePath.equals(servletPath)) {
      return true;
    }
    if (exposePath.equals(requestUri)) {
      return true;
    }
    return StringUtils.hasText(contextPath)
        && requestUri.startsWith(contextPath)
        && exposePath.equals(requestUri.substring(contextPath.length()));
  }

  /**
   * Defines a bean for the {@link AuthorizationGrantedAuthorityLoader}, which is responsible for
   * loading granted authorities based on JWT claims.
   *
   * <p>This implementation currently returns an empty list, but it can be customized to extract
   * authorities from JWT claims or other sources as needed.
   *
   * @return a new instance of {@link AuthorizationGrantedAuthorityLoader}
   */
  @Bean
  public AuthorizationGrantedAuthorityLoader authorizationGrantedAuthorityLoader() {
    // The authenticated subject's policy is added by AuthorizationContextFilter.
    return claims -> Collections.emptyList();
  }

  /**
   * Creates a bean for AuthorizationContextResolver that uses Redis for caching authorization
   * contexts.
   *
   * @param cacheService the CacheService implementation for interacting with Redis to store and
   *     retrieve authorization contexts
   * @param authorizationContextService the AuthorizationContextService for calculating
   *     authorization contexts when not found in cache
   * @return an instance of AuthorizationContextResolver configured to use Redis for caching
   */
  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(
      org.simplepoint.platform.composition.ModulePlan.class)
  public AuthorizationContextResolver authorizationContextResolver(
      CacheService cacheService,
      AuthorizationContextService authorizationContextService,
      OAuth2ResourceServerProperties resourceServerProperties,
      Environment environment)
      throws GeneralException, IOException {
    String userInfoUri = environment.getProperty("simplepoint.security.oauth2.user-info-uri");
    URI userInfoEndpoint =
        StringUtils.hasText(userInfoUri)
            ? URI.create(userInfoUri)
            : OIDCProviderMetadata.resolve(
                    Issuer.parse(resourceServerProperties.getJwt().getIssuerUri()))
                .getUserInfoEndpointURI();
    return new AuthorizationContextResolver(
        "simplepoint:security:authorization-context:",
        cacheService,
        authorizationContextService,
        userInfoEndpoint);
  }
}
