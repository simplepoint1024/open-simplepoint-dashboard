package com.simplepoint.service.router.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.simplepoint.service.router.invocation.ClientCredentialsServiceRouterAccessTokenProvider;
import com.simplepoint.service.router.invocation.IsolatedLocalInvoker;
import com.simplepoint.service.router.invocation.LocalInvocationContext;
import com.simplepoint.service.router.invocation.NoOpServiceRouterAccessTokenProvider;
import com.simplepoint.service.router.invocation.RemoteInvoker;
import com.simplepoint.service.router.invocation.RestClientRemoteInvoker;
import com.simplepoint.service.router.invocation.ServiceInvocationDispatcher;
import com.simplepoint.service.router.invocation.ServiceRouterAccessTokenProvider;
import com.simplepoint.service.router.loadbalance.LoadBalancer;
import com.simplepoint.service.router.loadbalance.RoundRobinLoadBalancer;
import com.simplepoint.service.router.metrics.MicrometerServiceRouterMeterRecorder;
import com.simplepoint.service.router.metrics.ServiceRouterMetricsRegistry;
import com.simplepoint.service.router.registry.ApplicationContextLocalServiceRegistry;
import com.simplepoint.service.router.registry.CapabilityRegistry;
import com.simplepoint.service.router.registry.LocalServiceRegistry;
import com.simplepoint.service.router.routing.DiscoveryClientServiceDiscovery;
import com.simplepoint.service.router.routing.ServiceDiscovery;
import com.simplepoint.service.router.tracing.MicrometerTraceHeaderPropagator;
import com.simplepoint.service.router.tracing.TraceHeaderPropagator;
import com.simplepoint.service.router.web.ServiceRouterController;
import com.simplepoint.service.router.web.ServiceRouterTraceFilter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import jakarta.servlet.Filter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runtime beans for service routing. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ServiceRouterProperties.class)
public class ServiceRouterRuntimeConfiguration {

  /**
   * Creates the default ObjectMapper when the application has none.
   *
   * @return object mapper
   */
  @Bean
  @ConditionalOnMissingBean
  public ObjectMapper serviceRouterObjectMapper() {
    ObjectMapper objectMapper = new ObjectMapper();
    objectMapper.registerModule(new JavaTimeModule());
    return objectMapper;
  }

  /**
   * Creates the local routed service registry.
   *
   * @param applicationContext Spring application context
   * @return local provider registry
   */
  @Bean
  @ConditionalOnMissingBean
  public LocalServiceRegistry localServiceRegistry(final ApplicationContext applicationContext) {
    return new ApplicationContextLocalServiceRegistry(applicationContext);
  }

  /**
   * Creates a registry exposing local routed capabilities.
   *
   * @param localServiceRegistry local provider registry
   * @param properties host routing settings
   * @return capability registry
   */
  @Bean
  @ConditionalOnMissingBean
  public CapabilityRegistry capabilityRegistry(
      final LocalServiceRegistry localServiceRegistry, final ServiceRouterProperties properties) {
    return new CapabilityRegistry(localServiceRegistry, properties.getProvider().isEnabled());
  }

  /**
   * Creates a lightweight in-JVM RPC metrics registry for routed invocations, optionally forwarding
   * bounded metrics to Micrometer when available.
   *
   * @param meterRecorderProvider optional external meter recorder
   * @return service router metrics registry
   */
  @Bean
  @ConditionalOnMissingBean
  public ServiceRouterMetricsRegistry serviceRouterMetricsRegistry(
      final ObjectProvider<ServiceRouterMetricsRegistry.MeterRecorder> meterRecorderProvider) {
    return new ServiceRouterMetricsRegistry(meterRecorderProvider.getIfAvailable());
  }

  /**
   * Creates the default route load balancer.
   *
   * @return load balancer
   */
  @Bean
  @ConditionalOnMissingBean
  public LoadBalancer serviceRouterLoadBalancer() {
    return new RoundRobinLoadBalancer();
  }

  /**
   * Creates service discovery.
   *
   * @param discoveryClientProvider optional Spring Cloud discovery client
   * @param properties router properties
   * @return service discovery
   */
  @Bean
  @ConditionalOnMissingBean
  public ServiceDiscovery serviceDiscovery(
      final ObjectProvider<DiscoveryClient> discoveryClientProvider,
      final ServiceRouterProperties properties) {
    DiscoveryClient discoveryClient = discoveryClientProvider.getIfAvailable();
    if (discoveryClient == null) {
      return service -> java.util.List.of();
    }
    return new DiscoveryClientServiceDiscovery(discoveryClient, properties);
  }

  /**
   * Creates the default RestClient for remote invocations.
   *
   * @param properties router properties
   * @return RestClient
   */
  @Bean
  @ConditionalOnMissingBean
  public RestClient serviceRouterRestClient(final ServiceRouterProperties properties) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(properties.getHttp().getConnectTimeout());
    requestFactory.setReadTimeout(properties.getHttp().getReadTimeout());
    return RestClient.builder().requestFactory(requestFactory).build();
  }

  /**
   * Creates the default service access token provider.
   *
   * @param serviceRouterRestClient HTTP client
   * @param properties router properties
   * @return access token provider
   */
  @Bean
  @ConditionalOnMissingBean
  public ServiceRouterAccessTokenProvider serviceRouterAccessTokenProvider(
      final RestClient serviceRouterRestClient, final ServiceRouterProperties properties) {
    if ("oauth2".equalsIgnoreCase(properties.getInternalAuth().getMode())) {
      return new ClientCredentialsServiceRouterAccessTokenProvider(
          serviceRouterRestClient, properties.getInternalAuth().getOauth2());
    }
    return new NoOpServiceRouterAccessTokenProvider();
  }

  /**
   * Creates the default remote invoker.
   *
   * @param serviceRouterRestClient HTTP client
   * @param properties router properties
   * @param accessTokenProvider service access token provider
   * @param objectMapper application JSON configuration
   * @param traceHeaderPropagatorProvider optional trace header propagator
   * @return remote invoker
   */
  @Bean
  @ConditionalOnMissingBean
  public RemoteInvoker remoteInvoker(
      final RestClient serviceRouterRestClient,
      final ServiceRouterProperties properties,
      final ServiceRouterAccessTokenProvider accessTokenProvider,
      final ObjectMapper objectMapper,
      final ObjectProvider<TraceHeaderPropagator> traceHeaderPropagatorProvider) {
    return new RestClientRemoteInvoker(
        serviceRouterRestClient,
        properties,
        accessTokenProvider,
        objectMapper,
        traceHeaderPropagatorProvider.getIfAvailable(TraceHeaderPropagator::defaults));
  }

  /**
   * Creates the inbound request dispatcher.
   *
   * @param localServiceRegistry local provider registry
   * @param objectMapper JSON value converter
   * @return dispatcher
   */
  @Bean
  @ConditionalOnMissingBean
  public ServiceInvocationDispatcher serviceInvocationDispatcher(
      final LocalServiceRegistry localServiceRegistry, final ObjectMapper objectMapper) {
    return new ServiceInvocationDispatcher(localServiceRegistry, objectMapper);
  }

  /** Creates a bounded local transport; no worker starts until an isolated call is requested. */
  @Bean
  @ConditionalOnMissingBean
  public IsolatedLocalInvoker isolatedLocalInvoker(
      final ServiceInvocationDispatcher dispatcher,
      final ObjectMapper mapper,
      final ObjectProvider<LocalInvocationContext> contexts,
      final ServiceRouterProperties properties) {
    return new IsolatedLocalInvoker(
        dispatcher,
        mapper,
        contexts.orderedStream().toList(),
        properties.getConsumer().getLocalMaxConcurrent(),
        properties.getConsumer().getLocalMaxDepth(),
        properties.getHttp().getReadTimeout());
  }

  /**
   * Creates the HTTP endpoint for inbound routed invocations.
   *
   * @param dispatcher invocation dispatcher
   * @return service router controller
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnProperty(
      prefix = "simplepoint.service-router.provider",
      name = "enabled",
      matchIfMissing = true)
  public ServiceRouterController serviceRouterController(
      final ServiceInvocationDispatcher dispatcher) {
    return new ServiceRouterController(dispatcher);
  }

  /** Optional Servlet filter binding incoming W3C and fallback trace headers on provider calls. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass({Filter.class, OncePerRequestFilter.class})
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  @ConditionalOnProperty(
      prefix = "simplepoint.service-router.provider",
      name = "enabled",
      matchIfMissing = true)
  static class ServletTraceFilterConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ServiceRouterTraceFilter serviceRouterTraceFilter(final ServiceRouterProperties properties) {
      return new ServiceRouterTraceFilter(properties.getProvider().getExposePath());
    }
  }

  /** Optional Micrometer metrics export for Service Router RPC latency and call counts. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(MeterRegistry.class)
  static class MicrometerMetricsConfiguration {

    @Bean
    @ConditionalOnBean(MeterRegistry.class)
    @ConditionalOnMissingBean(ServiceRouterMetricsRegistry.MeterRecorder.class)
    ServiceRouterMetricsRegistry.MeterRecorder micrometerServiceRouterMeterRecorder(
        final MeterRegistry meterRegistry) {
      return new MicrometerServiceRouterMeterRecorder(meterRegistry);
    }
  }

  /** Optional Micrometer Tracing bridge injecting active OpenTelemetry spans on outbound RPCs. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass({Tracer.class, Propagator.class})
  static class MicrometerTracingConfiguration {

    @Bean
    @ConditionalOnBean({Tracer.class, Propagator.class})
    @ConditionalOnMissingBean(TraceHeaderPropagator.class)
    TraceHeaderPropagator micrometerTraceHeaderPropagator(
        final Tracer tracer, final Propagator propagator) {
      return new MicrometerTraceHeaderPropagator(tracer, propagator);
    }
  }
}
