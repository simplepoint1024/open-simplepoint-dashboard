package com.simplepoint.service.router.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.simplepoint.service.router.config.ServiceRouterProperties;
import com.simplepoint.service.router.invocation.RemoteRequest;
import com.simplepoint.service.router.invocation.RemoteResponse;
import com.simplepoint.service.router.invocation.RestClientRemoteInvoker;
import com.simplepoint.service.router.invocation.ServiceInvocationDispatcher;
import com.simplepoint.service.router.loadbalance.RoundRobinLoadBalancer;
import com.simplepoint.service.router.metadata.RoutedServiceMetadata;
import com.simplepoint.service.router.metadata.RoutedServiceMetadataResolver;
import com.simplepoint.service.router.metrics.MicrometerServiceRouterMeterRecorder;
import com.simplepoint.service.router.metrics.ServiceRouterMetricsRegistry;
import com.simplepoint.service.router.proxy.ServiceRouterInvocationHandler;
import com.simplepoint.service.router.registry.LocalRoutedService;
import com.simplepoint.service.router.registry.LocalServiceRegistry;
import com.simplepoint.service.router.routing.ServiceRoute;
import com.simplepoint.service.router.web.ServiceRouterController;
import com.simplepoint.service.router.web.ServiceRouterTraceFilter;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.remoting.RemoteContract;
import org.slf4j.MDC;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.client.MockMvcClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

class TracePropagationTest {

  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String VALID_SPAN_ID = "00f067aa0ba902b7";
  private static final String VALID_TRACEPARENT =
      "00-" + VALID_TRACE_ID + "-" + VALID_SPAN_ID + "-01";

  @AfterEach
  void cleanMdc() {
    MDC.clear();
  }

  @Test
  void outgoingInvokerPropagatesW3cAndCorrelationHeadersFromMdc() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    final RestClientRemoteInvoker invoker =
        new RestClientRemoteInvoker(builder.build(), new ServiceRouterProperties());

    MDC.put(TraceContext.MDC_TRACEPARENT, VALID_TRACEPARENT);
    MDC.put(TraceContext.MDC_TRACESTATE, "vendor=simplepoint");
    MDC.put(TraceContext.MDC_REQUEST_ID, "req-9981");

    server
        .expect(requestTo("http://common/_simplepoint/service-router/invoke"))
        .andExpect(header(TraceContext.TRACEPARENT_HEADER, VALID_TRACEPARENT))
        .andExpect(header(TraceContext.TRACESTATE_HEADER, "vendor=simplepoint"))
        .andExpect(header(TraceContext.TRACE_ID_HEADER, VALID_TRACE_ID))
        .andExpect(header(TraceContext.REQUEST_ID_HEADER, "req-9981"))
        .andRespond(
            withSuccess(
                "{\"success\":true,\"data\":\"ok\",\"errorCode\":null,\"message\":null}",
                MediaType.APPLICATION_JSON));

    final RemoteResponse response =
        invoker.invoke(
            new ServiceRoute("common", "common-1", URI.create("http://common"), Map.of()),
            new RemoteRequest("sample.Service", "1.0", "ping", List.of(), "fallback-ignored"));

    assertThat(response.success()).isTrue();
    server.verify();
  }

  @Test
  void outgoingInvokerSynthesizesValidW3cTraceparentWhenNoMdcExists() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    final RestClientRemoteInvoker invoker =
        new RestClientRemoteInvoker(builder.build(), new ServiceRouterProperties());

    server
        .expect(requestTo("http://common/_simplepoint/service-router/invoke"))
        .andExpect(
            header(
                TraceContext.TRACEPARENT_HEADER,
                Matchers.matchesPattern("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$")))
        .andExpect(header(TraceContext.TRACE_ID_HEADER, "legacy-trace-id"))
        .andExpect(header(TraceContext.REQUEST_ID_HEADER, "legacy-trace-id"))
        .andRespond(
            withSuccess(
                "{\"success\":true,\"data\":\"ok\",\"errorCode\":null,\"message\":null}",
                MediaType.APPLICATION_JSON));

    final RemoteResponse response =
        invoker.invoke(
            new ServiceRoute("common", "common-1", URI.create("http://common"), Map.of()),
            new RemoteRequest("sample.Service", "1.0", "ping", List.of(), "legacy-trace-id"));

    assertThat(response.success()).isTrue();
    server.verify();
  }

  @Test
  void micrometerTraceHeaderPropagatorInjectsActiveSpanContext() {
    final Tracer tracer = mock(Tracer.class);
    final Span span = mock(Span.class);
    final io.micrometer.tracing.TraceContext spanContext =
        mock(io.micrometer.tracing.TraceContext.class);
    final Propagator propagator = mock(Propagator.class);

    when(tracer.currentSpan()).thenReturn(span);
    when(span.context()).thenReturn(spanContext);
    when(spanContext.traceId()).thenReturn(VALID_TRACE_ID);
    doAnswer(
            invocation -> {
              final HttpHeaders carrier = invocation.getArgument(1);
              @SuppressWarnings("unchecked")
              final Propagator.Setter<HttpHeaders> setter = invocation.getArgument(2);
              setter.set(carrier, TraceContext.TRACEPARENT_HEADER, VALID_TRACEPARENT);
              setter.set(carrier, TraceContext.TRACESTATE_HEADER, "otel=1");
              return null;
            })
        .when(propagator)
        .inject(eq(spanContext), any(HttpHeaders.class), any());

    final HttpHeaders headers = new HttpHeaders();
    new MicrometerTraceHeaderPropagator(tracer, propagator)
        .inject(new RemoteRequest("s", "1", "m", List.of(), "fallback"), headers);

    assertThat(headers.getFirst(TraceContext.TRACEPARENT_HEADER)).isEqualTo(VALID_TRACEPARENT);
    assertThat(headers.getFirst(TraceContext.TRACESTATE_HEADER)).isEqualTo("otel=1");
    assertThat(headers.getFirst(TraceContext.TRACE_ID_HEADER)).isEqualTo(VALID_TRACE_ID);
    assertThat(headers.getFirst(TraceContext.REQUEST_ID_HEADER)).isNotBlank();
  }

  @Test
  void inboundFilterBindsW3cHeadersToMdcAndRestoresPreviousState() throws Exception {
    final ServiceRouterTraceFilter filter =
        new ServiceRouterTraceFilter("/_simplepoint/service-router/invoke");
    MDC.put(TraceContext.MDC_TRACE_ID, "outer-trace");

    final MockHttpServletRequest request =
        new MockHttpServletRequest("POST", "/_simplepoint/service-router/invoke");
    request.setServletPath("/_simplepoint/service-router/invoke");
    request.addHeader(TraceContext.TRACEPARENT_HEADER, VALID_TRACEPARENT);
    request.addHeader(TraceContext.TRACESTATE_HEADER, "tenant=acme");
    request.addHeader(TraceContext.REQUEST_ID_HEADER, "req-inbound-7");
    final MockHttpServletResponse response = new MockHttpServletResponse();

    final AtomicReference<TraceContext.Snapshot> observedSnapshot = new AtomicReference<>();
    final AtomicReference<String> observedMdcTraceId = new AtomicReference<>();
    final AtomicReference<String> observedMdcSpanId = new AtomicReference<>();
    final AtomicReference<String> observedMdcRequestId = new AtomicReference<>();

    filter.doFilter(
        request,
        response,
        (req, res) -> {
          observedSnapshot.set(TraceContext.current());
          observedMdcTraceId.set(MDC.get(TraceContext.MDC_TRACE_ID));
          observedMdcSpanId.set(MDC.get(TraceContext.MDC_SPAN_ID));
          observedMdcRequestId.set(MDC.get(TraceContext.MDC_REQUEST_ID));
        });

    assertThat(observedSnapshot.get()).isNotNull();
    assertThat(observedSnapshot.get().traceparent()).isEqualTo(VALID_TRACEPARENT);
    assertThat(observedSnapshot.get().tracestate()).isEqualTo("tenant=acme");
    assertThat(observedSnapshot.get().traceId()).isEqualTo(VALID_TRACE_ID);
    assertThat(observedSnapshot.get().spanId()).isEqualTo(VALID_SPAN_ID);
    assertThat(observedSnapshot.get().requestId()).isEqualTo("req-inbound-7");
    assertThat(observedMdcTraceId.get()).isEqualTo(VALID_TRACE_ID);
    assertThat(observedMdcSpanId.get()).isEqualTo(VALID_SPAN_ID);
    assertThat(observedMdcRequestId.get()).isEqualTo("req-inbound-7");
    assertThat(response.getHeader(TraceContext.TRACE_ID_HEADER)).isEqualTo(VALID_TRACE_ID);
    assertThat(response.getHeader(TraceContext.REQUEST_ID_HEADER)).isEqualTo("req-inbound-7");

    // Previous MDC and ThreadLocal state must be cleanly restored after filter exits.
    assertThat(TraceContext.current()).isNull();
    assertThat(MDC.get(TraceContext.MDC_TRACE_ID)).isEqualTo("outer-trace");
    assertThat(MDC.get(TraceContext.MDC_SPAN_ID)).isNull();
    assertThat(MDC.get(TraceContext.MDC_REQUEST_ID)).isNull();
  }

  @Test
  void inboundFilterIgnoresMalformedHeadersAndSkipsNonRouterPaths() throws Exception {
    final ServiceRouterTraceFilter filter =
        new ServiceRouterTraceFilter("/_simplepoint/service-router/invoke");

    final MockHttpServletRequest nonRouter = new MockHttpServletRequest("GET", "/api/users");
    nonRouter.setServletPath("/api/users");
    final AtomicReference<TraceContext.Snapshot> nonRouterSnapshot = new AtomicReference<>();
    filter.doFilter(
        nonRouter,
        new MockHttpServletResponse(),
        (req, res) -> nonRouterSnapshot.set(TraceContext.current()));
    assertThat(nonRouterSnapshot.get()).isNull();

    final MockHttpServletRequest malformed =
        new MockHttpServletRequest("POST", "/_simplepoint/service-router/invoke");
    malformed.setServletPath("/_simplepoint/service-router/invoke");
    malformed.addHeader(TraceContext.TRACEPARENT_HEADER, "00-invalid\r\nInjected: yes");
    malformed.addHeader(TraceContext.TRACE_ID_HEADER, "fallback-trace-42");
    final MockHttpServletResponse response = new MockHttpServletResponse();
    final AtomicReference<TraceContext.Snapshot> observed = new AtomicReference<>();
    filter.doFilter(malformed, response, new MockFilterChain() {
      @Override
      public void doFilter(
          final jakarta.servlet.ServletRequest req, final jakarta.servlet.ServletResponse res) {
        observed.set(TraceContext.current());
      }
    });

    assertThat(observed.get()).isNotNull();
    assertThat(observed.get().traceId()).isEqualTo("fallback-trace-42");
    assertThat(observed.get().traceparent()).matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$");
  }

  @Test
  void endToEndRemoteRpcPropagatesTraceHeadersAndRecordsMicrometerMetrics() throws Exception {
    final ObjectMapper mapper = new ObjectMapper();
    final AtomicReference<TraceContext.Snapshot> providerObserved = new AtomicReference<>();
    final TraceEchoService provider =
        () -> {
          providerObserved.set(TraceContext.current());
          return MDC.get(TraceContext.MDC_TRACE_ID);
        };
    final RoutedServiceMetadata metadata =
        RoutedServiceMetadataResolver.resolve(TraceEchoService.class).orElseThrow();
    final LocalRoutedService local =
        new LocalRoutedService(metadata, () -> provider, TraceEchoService.class);
    final LocalServiceRegistry registry =
        new LocalServiceRegistry() {
          @Override
          public Optional<LocalRoutedService> find(final String name, final String version) {
            return local.metadata().name().equals(name)
                    && local.metadata().version().equals(version)
                ? Optional.of(local)
                : Optional.empty();
          }

          @Override
          public Collection<LocalRoutedService> all() {
            return List.of(local);
          }
        };

    final ServiceInvocationDispatcher dispatcher =
        new ServiceInvocationDispatcher(registry, mapper);
    final ServiceRouterTraceFilter traceFilter =
        new ServiceRouterTraceFilter("/_simplepoint/service-router/invoke");
    final MockMvc mvc =
        MockMvcBuilders.standaloneSetup(new ServiceRouterController(dispatcher))
            .addFilters(traceFilter)
            .build();

    // Verify filter echoes headers on direct MockMvc call too.
    mvc.perform(
            post("/_simplepoint/service-router/invoke")
                .contentType(MediaType.APPLICATION_JSON)
                .header(TraceContext.TRACEPARENT_HEADER, VALID_TRACEPARENT)
                .header(TraceContext.REQUEST_ID_HEADER, "req-direct-1")
                .content(
                    "{\"service\":\"trace.echo\",\"version\":\"1.0\",\"method\":\"currentTrace\",\"args\":[],\"traceId\":\"x\"}"))
        .andExpect(status().isOk())
        .andExpect(MockMvcResultMatchers.header().string(TraceContext.TRACE_ID_HEADER, VALID_TRACE_ID))
        .andExpect(MockMvcResultMatchers.header().string(TraceContext.REQUEST_ID_HEADER, "req-direct-1"));

    final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    final ServiceRouterMetricsRegistry metricsRegistry =
        new ServiceRouterMetricsRegistry(new MicrometerServiceRouterMeterRecorder(meterRegistry));
    final ServiceRouterProperties properties = new ServiceRouterProperties();
    properties.getConsumer().setLocalFirst(false);
    final RestClient restClient =
        RestClient.builder().requestFactory(new MockMvcClientHttpRequestFactory(mvc)).build();
    final RestClientRemoteInvoker invoker =
        new RestClientRemoteInvoker(restClient, properties, () -> null, mapper);

    try (StaticApplicationContext context = new StaticApplicationContext();
        TraceContext.Scope ignored =
            TraceContext.openScope(
                new TraceContext.Snapshot(
                    VALID_TRACEPARENT,
                    "env=prod",
                    VALID_TRACE_ID,
                    VALID_SPAN_ID,
                    "req-e2e-99"))) {
      final ServiceRouterInvocationHandler handler =
          new ServiceRouterInvocationHandler(
              TraceEchoService.class,
              metadata,
              registry,
              ignoredMeta ->
                  List.of(new ServiceRoute("common", "common-1", URI.create("http://common"), Map.of())),
              new RoundRobinLoadBalancer(),
              invoker,
              mapper,
              properties,
              context,
              metricsRegistry);
      final TraceEchoService proxy =
          (TraceEchoService)
              Proxy.newProxyInstance(
                  TraceEchoService.class.getClassLoader(),
                  new Class<?>[] {TraceEchoService.class},
                  handler);

      final String observedTraceId = proxy.currentTrace();
      assertThat(observedTraceId).isEqualTo(VALID_TRACE_ID);
      assertThat(providerObserved.get()).isNotNull();
      assertThat(providerObserved.get().traceparent()).isEqualTo(VALID_TRACEPARENT);
      assertThat(providerObserved.get().tracestate()).isEqualTo("env=prod");
      assertThat(providerObserved.get().requestId()).isEqualTo("req-e2e-99");
    }

    final Timer timer =
        meterRegistry
            .find(MicrometerServiceRouterMeterRecorder.RPC_DURATION_METRIC)
            .tag("capability", "trace.echo:1.0")
            .tag("method", "currentTrace")
            .tag("target", "common")
            .tag("call_type", "remote")
            .tag("outcome", "success")
            .timer();
    assertThat(timer).isNotNull();
    assertThat(timer.count()).isEqualTo(1L);

    final Counter counter =
        meterRegistry
            .find(MicrometerServiceRouterMeterRecorder.RPC_CALLS_METRIC)
            .tag("capability", "trace.echo:1.0")
            .tag("outcome", "success")
            .counter();
    assertThat(counter).isNotNull();
    assertThat(counter.count()).isEqualTo(1.0d);
  }

  @RemoteContract(name = "trace.echo", version = "1.0")
  public interface TraceEchoService {
    String currentTrace();
  }
}
